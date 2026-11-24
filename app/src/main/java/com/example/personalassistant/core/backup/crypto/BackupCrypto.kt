package com.example.personalassistant.core.backup.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Phase 30 P7.1：备份加密的密码学原语。
 *
 * ## 为什么单独一个文件
 * 这里全是**纯函数**（只依赖 JDK 的 `javax.crypto` / `java.security`），
 * 不碰任何 Android API —— 所以能在 JVM 单元测试里直接跑，
 * 不用 Robolectric、也不用真机。加密算法一旦写错，测试就该立刻炸，
 * 而不是等到用户把备份导出去才发现。
 *
 * ## 算法参数（不要随便改）
 * - KDF：**PBKDF2-HmacSHA256**，迭代 [KDF_ITERATIONS] 次，盐 [SALT_LENGTH] 字节随机
 * - 加密：**AES-256-GCM**，nonce [NONCE_LENGTH] 字节，认证标签 128 bit
 *
 * ⚠️ **每份备份都要用独立的随机盐与随机 nonce**。
 * 复用盐 + 复用 nonce 是致命的：GCM 下 nonce 重复会直接泄漏认证密钥，
 * 攻击者可以伪造出「看起来合法」的备份。盐重复则会让同一口令派生出同一把密钥，
 * 两份备份的密钥流关系被暴露。这里每个入口都调 [randomSalt] / [randomNonce]，
 * 不接受调用方传进来的固定值。
 *
 * ## 为什么用标准库而不是自己写
 * PBKDF2 / AES-GCM 都是 JDK 自带的成熟实现，自己写只会引入漏洞。
 * 本文件只做「参数选择 + 编排」，不做任何算法实现。
 */
object BackupCrypto {

    /** KDF 算法名（JDK / Android 均内置） */
    const val KDF_ALGORITHM: String = "PBKDF2WithHmacSHA256"

    /**
     * PBKDF2 迭代次数。
     *
     * 取 10 万是 OWASP 对 PBKDF2-HMAC-SHA256 的最低推荐值；
     * 口令的熵本来就低（用户随手打的几个字符），
     * 迭代次数是拖慢离线爆破的唯一手段，不能为了「导出快一点」就调低。
     */
    const val KDF_ITERATIONS: Int = 100_000

    /** 盐长度（字节）。16 字节 = 128 bit，与 PBKDF2 推荐的盐长度一致 */
    const val SALT_LENGTH: Int = 16

    /** GCM nonce 长度（字节）。12 字节 = 96 bit，是 GCM 的标准 nonce 长度 */
    const val NONCE_LENGTH: Int = 12

    /** GCM 认证标签长度（bit）。128 bit 是 GCM 的标准标签长度 */
    const val TAG_LENGTH_BITS: Int = 128

    /** AES 密钥长度（bit）。256 bit */
    const val KEY_LENGTH_BITS: Int = 256

    /** 派生密钥算法名 */
    const val KEY_ALGORITHM: String = "AES"

    /** Cipher 变换：AES / GCM / 无填充（GCM 是流模式，自带认证标签，不需要填充） */
    private const val CIPHER_TRANSFORMATION: String = "AES/GCM/NoPadding"

    private val secureRandom: SecureRandom = SecureRandom()

    /** 生成一份全新的随机盐 */
    fun randomSalt(): ByteArray = ByteArray(SALT_LENGTH).also { secureRandom.nextBytes(it) }

    /** 生成一份全新的随机 nonce */
    fun randomNonce(): ByteArray = ByteArray(NONCE_LENGTH).also { secureRandom.nextBytes(it) }

    /**
     * 用口令 + 盐派生 AES-256 密钥。
     *
     * @param passphrase 用户口令（用完应由调用方擦掉）
     * @param salt 盐（必须与加密时用的是同一份）
     * @param iterations PBKDF2 迭代次数（必须与加密时用的是同一份）
     */
    fun deriveKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = KDF_ITERATIONS,
    ): SecretKey {
        require(passphrase.isNotEmpty()) { "口令不能为空" }
        require(salt.isNotEmpty()) { "盐不能为空" }
        require(iterations > 0) { "迭代次数必须为正数" }
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
            SecretKeySpec(factory.generateSecret(spec).encoded, KEY_ALGORITHM)
        } finally {
            // PBEKeySpec 内部会把口令复制进 char[] —— 用完立刻擦掉，
            // 别让它留在堆里等 GC（口令在内存里多活一会儿都是风险）。
            spec.clearPassword()
        }
    }

    /**
     * 用**给定**的 nonce 加密，返回「密文 + 认证标签」（GCM 的 tag 由 JCE 追加在末尾）。
     *
     * 这条路径用于口令模式：密钥是 [deriveKey] 出来的普通 [SecretKeySpec]，
     * nonce 由我们自己生成并写进容器头。
     */
    fun encrypt(plain: ByteArray, key: SecretKey, nonce: ByteArray): ByteArray {
        require(nonce.size == NONCE_LENGTH) { "nonce 必须是 $NONCE_LENGTH 字节，实际 ${nonce.size}" }
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, nonce))
        return cipher.doFinal(plain)
    }

    /**
     * 让 [Cipher] 自己生成 nonce（AndroidKeyStore 的密钥**只允许**这条路径）。
     *
     * AndroidKeyStore 对 GCM 密钥默认 `setRandomizedEncryptionRequired(true)`，
     * 调用方自己塞 IV 会被拒（`Caller-provided IV not permitted`）。
     * 所以设备密钥模式下必须让 Keystore 生成 IV，再把生成的 IV 写进容器头。
     *
     * @return nonce（12 字节）+ 密文与标签
     */
    fun encryptWithGeneratedNonce(plain: ByteArray, key: SecretKey): EncryptedPayload {
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val nonce = cipher.iv
        require(nonce.size == NONCE_LENGTH) { "nonce 必须是 $NONCE_LENGTH 字节，实际 ${nonce.size}" }
        return EncryptedPayload(nonce, cipher.doFinal(plain))
    }

    /**
     * 解密。
     *
     * GCM 的 tag 校验由 JCE 负责：密文被篡改 / 密钥不对 / nonce 不对，
     * 都会在这里抛 [javax.crypto.AEADBadTagException]（调用方负责翻译成用户能懂的错误）。
     */
    fun decrypt(cipherText: ByteArray, key: SecretKey, nonce: ByteArray): ByteArray {
        require(nonce.size == NONCE_LENGTH) { "nonce 必须是 $NONCE_LENGTH 字节，实际 ${nonce.size}" }
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, nonce))
        return cipher.doFinal(cipherText)
    }
}

/**
 * 一次加密的产物：nonce 与「密文 + 认证标签」。
 *
 * 刻意不做成 data class —— [ByteArray] 的 equals 是引用比较，
 * data class 会自动生成按引用比较的 equals/hashCode，测试里断言「两次加密结果相同」
 * 时会得到误导性的结果。普通类不生成 equals，两次加密天然「不相等」。
 */
class EncryptedPayload(
    val nonce: ByteArray,
    val cipherText: ByteArray,
)
