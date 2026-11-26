package com.example.personalassistant.core.backup.crypto

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.SecretKey

/**
 * Phase 30 P7.1：加密备份的**外层容器**格式。
 *
 * ## 容器 = 明文 ZIP 外面再包一层
 * ZIP 内部结构一个字都不动（`manifest.json` / `checksums.json` / `data` 目录下的各表 JSON），
 * 只是整包 ZIP 字节被当成明文丢进容器里加密。
 * 这样做的理由：老备份（纯 ZIP）原样能读，ZIP 里的 checksum 语义也完全不变
 * （checksum 仍然对**明文 JSON** 计算，只是算的时候已经解密完了）。
 *
 * ## 二进制布局（大端序）
 * ```
 * 偏移  长度  内容
 * 0     8     魔数 "CYRNBK01"（ASCII）
 * 8     1     容器版本（当前 = 1）
 * 9     4     KDF 迭代数（Int）
 * 13    16    盐（16 字节）
 * 29    12    nonce（12 字节）
 * 41    4     密文长度（Int，不含 GCM 认证标签 —— 标签由 JCE 追加在密文末尾）
 * 45    N     密文 + 16 字节 GCM 认证标签
 * ```
 * 头部固定 [HEADER_SIZE] = 45 字节。
 *
 * ## 迭代数 = 0 的含义
 * [DEVICE_KEY_ITERATIONS]（= 0）表示「**不做 KDF，直接用设备密钥**」——
 * 这是「免口令」模式的标记。这样读取端不必再猜「这份备份是用口令还是用设备密钥做的」：
 * 迭代数 > 0 → 口令模式（按头里的盐 + 迭代数派生）；迭代数 = 0 → 设备密钥模式。
 * 设备密钥模式下盐字段写全 0（不参与任何计算，写随机值反而会让人误以为它有意义）。
 *
 * ## 为什么靠魔数分流
 * manifest 在加密区里，**解密前读不到**，所以不能靠 manifest 里的 `encrypted` 字段分流。
 * 唯一能在解密前判断的，就是文件头这几个字节。
 */
object BackupContainer {

    /** 魔数：ASCII "CYRNBK01" */
    val MAGIC: ByteArray = "CYRNBK01".toByteArray(Charsets.US_ASCII)

    /** 魔数长度 */
    const val MAGIC_LENGTH: Int = 8

    /** 容器版本 */
    const val VERSION: Int = 1

    /** 盐长度（字节） */
    const val SALT_LENGTH: Int = BackupCrypto.SALT_LENGTH

    /** nonce 长度（字节） */
    const val NONCE_LENGTH: Int = BackupCrypto.NONCE_LENGTH

    /** 「直接用设备密钥、不做 KDF」的迭代数标记 */
    const val DEVICE_KEY_ITERATIONS: Int = 0

    /** 头部固定长度：8 + 1 + 4 + 16 + 12 + 4 */
    const val HEADER_SIZE: Int = MAGIC_LENGTH + 1 + 4 + SALT_LENGTH + NONCE_LENGTH + 4

    /**
     * 容器头。
     *
     * 刻意不做成 data class：[ByteArray] 的 equals 是引用比较，
     * data class 自动生成的 equals 会给出「内容相同也判不相等」的误导性结果。
     */
    class Header(
        val version: Int,
        val iterations: Int,
        val salt: ByteArray,
        val nonce: ByteArray,
        val cipherLength: Int,
    ) {
        /** true = 口令模式（迭代数 > 0，需要用盐 + 迭代数派生密钥） */
        val usesPassphrase: Boolean get() = iterations > DEVICE_KEY_ITERATIONS
    }

    /**
     * 判断这堆字节是不是加密容器。
     *
     * 只看前 8 个字节是不是魔数 —— 明文 ZIP 的头是 `PK\x03\x04`，
     * 与魔数不冲突，所以老备份不会被误判。
     */
    fun isEncrypted(bytes: ByteArray): Boolean {
        if (bytes.size < MAGIC_LENGTH) return false
        for (i in 0 until MAGIC_LENGTH) {
            if (bytes[i] != MAGIC[i]) return false
        }
        return true
    }

    /**
     * 解析容器头。
     *
     * @throws IllegalArgumentException 魔数不对 / 版本不支持 / 长度对不上
     */
    fun readHeader(container: ByteArray): Header {
        require(container.size >= HEADER_SIZE) {
            "容器长度不足：${container.size} < $HEADER_SIZE"
        }
        val buffer = ByteBuffer.wrap(container, 0, HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(MAGIC_LENGTH)
        buffer.get(magic)
        require(magic.contentEquals(MAGIC)) { "不是备份容器：魔数不匹配" }
        val version = buffer.get().toInt() and 0xFF
        require(version == VERSION) { "不支持的容器版本：$version" }
        val iterations = buffer.int
        val salt = ByteArray(SALT_LENGTH)
        buffer.get(salt)
        val nonce = ByteArray(NONCE_LENGTH)
        buffer.get(nonce)
        val cipherLength = buffer.int
        require(cipherLength >= 0) { "密文长度非法：$cipherLength" }
        require(HEADER_SIZE + cipherLength == container.size) {
            "密文长度与实际不符：声明 $cipherLength，实际 ${container.size - HEADER_SIZE}"
        }
        return Header(version, iterations, salt, nonce, cipherLength)
    }

    /**
     * 把明文 ZIP 包成加密容器。
     *
     * @param plain 明文 ZIP 字节
     * @param salt 盐（口令模式用随机盐；设备密钥模式传全 0）
     * @param iterations KDF 迭代数（设备密钥模式传 [DEVICE_KEY_ITERATIONS]）
     * @param nonce 12 字节随机 nonce
     * @param key 加密密钥
     */
    fun wrap(
        plain: ByteArray,
        salt: ByteArray,
        iterations: Int,
        nonce: ByteArray,
        key: SecretKey,
    ): ByteArray {
        require(nonce.size == NONCE_LENGTH) { "nonce 必须是 $NONCE_LENGTH 字节，实际 ${nonce.size}" }
        return wrapCipherText(BackupCrypto.encrypt(plain, key, nonce), salt, iterations, nonce)
    }

    /**
     * 用**已经算好的密文**组装容器头。
     *
     * 单独拆出来是因为设备密钥模式必须走
     * [BackupCrypto.encryptWithGeneratedNonce]（AndroidKeyStore 不允许调用方自塞 IV），
     * 那条路拿到的已经是「密文 + nonce」，不能再拿明文去重算一次。
     */
    fun wrapCipherText(
        cipherText: ByteArray,
        salt: ByteArray,
        iterations: Int,
        nonce: ByteArray,
    ): ByteArray {
        require(salt.size == SALT_LENGTH) { "盐必须是 $SALT_LENGTH 字节，实际 ${salt.size}" }
        require(nonce.size == NONCE_LENGTH) { "nonce 必须是 $NONCE_LENGTH 字节，实际 ${nonce.size}" }
        val out = ByteArray(HEADER_SIZE + cipherText.size)
        val buffer = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC)
        buffer.put(VERSION.toByte())
        buffer.putInt(iterations)
        buffer.put(salt)
        buffer.put(nonce)
        buffer.putInt(cipherText.size)
        buffer.put(cipherText)
        return out
    }

    /**
     * 解开容器，返回明文 ZIP 字节。
     *
     * 密钥由调用方根据 [readHeader] 的结果派生好再传进来 ——
     * 容器本身不懂「口令从哪来」，它只管字节布局。
     */
    fun unwrap(container: ByteArray, key: SecretKey): ByteArray {
        val header = readHeader(container)
        val cipherText = container.copyOfRange(HEADER_SIZE, HEADER_SIZE + header.cipherLength)
        return BackupCrypto.decrypt(cipherText, key, header.nonce)
    }

    /**
     * 口令模式的便捷封装：随机盐 + 随机 nonce + PBKDF2 派生。
     *
     * ⚠️ 每次调用都用**全新**的盐与 nonce —— 复用会毁掉 GCM 的安全性。
     *
     * ⚠️ 本方法**不擦**传入的 `passphrase` ——
     * 它是调用方的缓冲区，调用方可能还要复用（比如测试里连续包两次容器）。
     * 擦除口令是**导出流程**的责任，见
     * [com.example.personalassistant.core.backup.exporter.BackupExporter]。
     */
    fun wrapWithPassphrase(plain: ByteArray, passphrase: CharArray): ByteArray {
        val salt = BackupCrypto.randomSalt()
        val nonce = BackupCrypto.randomNonce()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        return wrap(plain, salt, BackupCrypto.KDF_ITERATIONS, nonce, key)
    }

    /**
     * 设备密钥模式的便捷封装：迭代数写 0（= 不做 KDF），nonce 由 Keystore 生成。
     *
     * AndroidKeyStore 的 GCM 密钥不允许调用方自塞 IV（默认
     * `setRandomizedEncryptionRequired(true)`），所以 nonce 必须让 Keystore 生成，
     * 再写回容器头 —— 读取端照常从头里取 nonce 解密。
     */
    fun wrapWithDeviceKey(plain: ByteArray, key: SecretKey): ByteArray {
        val encrypted = BackupCrypto.encryptWithGeneratedNonce(plain, key)
        return wrapCipherText(
            cipherText = encrypted.cipherText,
            salt = ByteArray(SALT_LENGTH),
            iterations = DEVICE_KEY_ITERATIONS,
            nonce = encrypted.nonce,
        )
    }
}
