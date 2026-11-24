package com.example.personalassistant.core.backup.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Phase 30 P7.1：Android Keystore 的最小封装。
 *
 * ## 抽成接口的理由
 * [BackupPassphraseStore] 依赖它，而口令存储逻辑本身是可以纯 JVM 测的
 * （只要把 Keystore 换成一个假实现）。所以这里把「平台相关」的部分收进接口，
 * 业务逻辑不直接摸 [KeyStore]。
 *
 * ## 两把钥匙
 * 1. **包装密钥**（[ALIAS_WRAP]）：用来加密「用户口令」本身。
 *    口令不落明文 —— DataStore 里只存它的密文。
 * 2. **备份设备密钥**（[ALIAS_DEVICE]）：「免口令模式」下直接拿来加密备份的
 *    不可导出密钥。备份文件离开本机就解不开，这是免口令模式的定义。
 *
 * 两把钥匙都在 AndroidKeyStore 里，**不可导出**（`getEncoded()` 会抛异常），
 * 也没有设置用户认证（`setUserAuthenticationRequired(false)`）——
 * 自动备份是后台任务，要求每次备份都弹指纹解锁会把自动备份废掉。
 */
interface BackupKeystore {

    /** 包装密钥：用来加密用户口令 */
    fun passphraseWrappingKey(): SecretKey

    /** 备份设备密钥：免口令模式直接用它加密备份（不可导出） */
    fun deviceKey(): SecretKey

    /** 用包装密钥加密一段字节（返回 iv + 密文 + tag） */
    fun encryptWithWrappingKey(plain: ByteArray): ByteArray

    /** 用包装密钥解密（入参是 iv + 密文 + tag） */
    fun decryptWithWrappingKey(cipherText: ByteArray): ByteArray
}

/**
 * 真机实现：AndroidKeyStore。
 *
 * ⚠️ AndroidKeyStore 的 GCM 密钥默认 `setRandomizedEncryptionRequired(true)`，
 * **调用方自塞 IV 会被拒**（`Caller-provided IV not permitted`）。
 * 所以这里的每一次加密都让 Keystore 自己生成 IV，再把生成的 IV 拼在密文前面存起来。
 */
class AndroidBackupKeystore : BackupKeystore {

    override fun passphraseWrappingKey(): SecretKey = keyAt(ALIAS_WRAP)

    override fun deviceKey(): SecretKey = keyAt(ALIAS_DEVICE)

    override fun encryptWithWrappingKey(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, passphraseWrappingKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain)
        return iv + cipherText
    }

    override fun decryptWithWrappingKey(cipherText: ByteArray): ByteArray {
        require(cipherText.size > GCM_IV_LENGTH) { "密文长度不足：${cipherText.size}" }
        val iv = cipherText.copyOfRange(0, GCM_IV_LENGTH)
        val body = cipherText.copyOfRange(GCM_IV_LENGTH, cipherText.size)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        // 解密时调用方提供 IV 是允许的（限制只针对加密方向）
        cipher.init(Cipher.DECRYPT_MODE, passphraseWrappingKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(body)
    }

    /** 取（或首次创建）指定 alias 的 AES-GCM 密钥 */
    private fun keyAt(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                // 不要求用户认证：自动备份是后台任务，不能每次都弹指纹
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        /** Keystore provider 名 */
        const val PROVIDER: String = "AndroidKeyStore"

        /** 包装密钥 alias：加密用户口令本身 */
        const val ALIAS_WRAP: String = "cyrene_backup_passphrase_wrap"

        /** 备份设备密钥 alias：免口令模式直接加密备份 */
        const val ALIAS_DEVICE: String = "cyrene_backup_device_key"

        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val KEY_SIZE_BITS = 256
    }
}
