package com.example.personalassistant.core.backup.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.GeneralSecurityException
import javax.crypto.SecretKey

/**
 * Phase 30 P7.3：备份加密的**密码学原语**单元测试。
 *
 * 测的是 [BackupCrypto] 里的纯函数 —— 只依赖 JDK 的 `javax.crypto`，
 * 所以在 JVM 上就能跑，不需要 Robolectric、不需要真机。
 *
 * ## 加密算法写错，测试就该立刻炸
 * 这一层如果写错（nonce 复用、GCM 模式用错、tag 不校验），
 * 编译期看不出来、单测也测不出来，用户要等到把备份导出去才发现。
 * 所以这里把「每个失败路径」都钉死。
 *
 * ## 为什么 KDF 迭代次数用生产默认值（10 万）而不是在测试里降级
 * 迭代次数是**安全参数**，不是性能旋钮：降级跑测试等于没测到真实配置。
 * PBKDF2-HMAC-SHA256 跑 10 万次在 JVM 上约几十毫秒 —— 整个测试类总共
 * 十几次派生，也就 1 秒上下，完全可以在 CI 里跑。
 * 所以这里**不**做「测试专用低迭代」的分叉，而是直接用
 * [BackupCrypto.KDF_ITERATIONS]，并且额外加一条用例把「10 万」这个值钉死。
 */
class BackupCryptoTest {

    private val passphrase = "correct horse battery staple".toCharArray()
    private val plain = "备份文件的明文内容".toByteArray(Charsets.UTF_8)

    // -----------------------------------------------------------------------
    // 1) 加解密往返
    // -----------------------------------------------------------------------

    @Test
    fun `加解密往返 明文一致`() {
        val salt = BackupCrypto.randomSalt()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        val nonce = BackupCrypto.randomNonce()

        val cipherText = BackupCrypto.encrypt(plain, key, nonce)
        val decrypted = BackupCrypto.decrypt(cipherText, key, nonce)

        assertArrayEquals("解密结果必须与明文逐字节一致", plain, decrypted)
    }

    @Test
    fun `空明文也能加解密`() {
        val salt = BackupCrypto.randomSalt()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        val nonce = BackupCrypto.randomNonce()

        val cipherText = BackupCrypto.encrypt(ByteArray(0), key, nonce)
        assertEquals(0, BackupCrypto.decrypt(cipherText, key, nonce).size)
    }

    // -----------------------------------------------------------------------
    // 2) 错误口令 → 必须失败
    // -----------------------------------------------------------------------

    @Test
    fun `错误口令解密必须失败`() {
        val salt = BackupCrypto.randomSalt()
        val nonce = BackupCrypto.randomNonce()
        val correctKey = BackupCrypto.deriveKey(passphrase, salt)
        val cipherText = BackupCrypto.encrypt(plain, correctKey, nonce)

        // 同样的盐，但口令不同 → 派生出的密钥不同 → GCM tag 校验必然不过
        val wrongKey = BackupCrypto.deriveKey("wrong passphrase".toCharArray(), salt)
        try {
            BackupCrypto.decrypt(cipherText, wrongKey, nonce)
            fail("错误口令必须解不开（悄悄解出垃圾数据比报错更糟）")
        } catch (e: GeneralSecurityException) {
            // 预期：AEADBadTagException（tag 校验失败）
        }
    }

    @Test
    fun `错误 nonce 解密必须失败`() {
        val salt = BackupCrypto.randomSalt()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        val cipherText = BackupCrypto.encrypt(plain, key, BackupCrypto.randomNonce())

        try {
            BackupCrypto.decrypt(cipherText, key, BackupCrypto.randomNonce())
            fail("nonce 对不上必须解不开")
        } catch (e: GeneralSecurityException) {
            // 预期
        }
    }

    // -----------------------------------------------------------------------
    // 3) 篡改密文 → 必须被拒
    // -----------------------------------------------------------------------

    @Test
    fun `篡改密文一个字节 必须解密失败`() {
        val salt = BackupCrypto.randomSalt()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        val nonce = BackupCrypto.randomNonce()
        val cipherText = BackupCrypto.encrypt(plain, key, nonce)

        // 改密文正文里的一个字节
        val tampered = cipherText.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0xFF).toByte()

        try {
            BackupCrypto.decrypt(tampered, key, nonce)
            fail("被篡改的密文必须解不开（GCM 的认证标签就是干这个的）")
        } catch (e: GeneralSecurityException) {
            // 预期
        }
    }

    @Test
    fun `篡改认证标签 必须解密失败`() {
        val salt = BackupCrypto.randomSalt()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        val nonce = BackupCrypto.randomNonce()
        val cipherText = BackupCrypto.encrypt(plain, key, nonce)

        // GCM 的认证标签在密文末尾 16 字节
        val tampered = cipherText.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0xFF).toByte()

        try {
            BackupCrypto.decrypt(tampered, key, nonce)
            fail("认证标签被改过必须解不开")
        } catch (e: GeneralSecurityException) {
            // 预期
        }
    }

    // -----------------------------------------------------------------------
    // 4) 同一份明文两次加密 → 结果必须不同（最重要的一条）
    // -----------------------------------------------------------------------

    @Test
    fun `同一份明文两次加密 结果必须不同`() {
        // 同一把密钥、同一份明文，只换 nonce
        val salt = BackupCrypto.randomSalt()
        val key = BackupCrypto.deriveKey(passphrase, salt)

        val nonce1 = BackupCrypto.randomNonce()
        val nonce2 = BackupCrypto.randomNonce()
        val cipher1 = BackupCrypto.encrypt(plain, key, nonce1)
        val cipher2 = BackupCrypto.encrypt(plain, key, nonce2)

        assertFalse(
            "两次加密的 nonce 不能相同（GCM 下 nonce 复用会直接泄漏认证密钥）",
            nonce1.contentEquals(nonce2),
        )
        assertFalse(
            "两次加密的密文不能相同（否则攻击者能看出「这两份备份内容一样」）",
            cipher1.contentEquals(cipher2),
        )
    }

    @Test
    fun `同一口令两次派生密钥必须不同（盐随机）`() {
        val salt1 = BackupCrypto.randomSalt()
        val salt2 = BackupCrypto.randomSalt()
        assertFalse("两次随机盐不能相同", salt1.contentEquals(salt2))

        val key1 = BackupCrypto.deriveKey(passphrase, salt1)
        val key2 = BackupCrypto.deriveKey(passphrase, salt2)
        assertFalse(
            "不同盐派生出的密钥必须不同（否则两份备份的密钥流关系被暴露）",
            key1.encoded.contentEquals(key2.encoded),
        )
    }

    @Test
    fun `randomSalt 与 randomNonce 每次都不一样`() {
        val salts = List(8) { BackupCrypto.randomSalt() }
        val nonces = List(8) { BackupCrypto.randomNonce() }
        assertEquals("8 个盐必须互不相同", 8, salts.distinctBy { it.toList() }.size)
        assertEquals("8 个 nonce 必须互不相同", 8, nonces.distinctBy { it.toList() }.size)
    }

    // -----------------------------------------------------------------------
    // 5) 算法参数钉死
    // -----------------------------------------------------------------------

    @Test
    fun `KDF 迭代次数必须是 10 万`() {
        // 迭代次数是拖慢离线爆破的唯一手段 —— 调低等于把备份的口令保护降级。
        // 这里把它钉死，谁想改必须先改这条测试并说明理由。
        assertEquals(
            "PBKDF2 迭代次数不能低于 OWASP 对 PBKDF2-HMAC-SHA256 的最低推荐值",
            100_000,
            BackupCrypto.KDF_ITERATIONS,
        )
    }

    @Test
    fun `盐 nonce 密钥长度符合规范`() {
        assertEquals("盐必须是 16 字节", 16, BackupCrypto.SALT_LENGTH)
        assertEquals("nonce 必须是 12 字节（GCM 标准长度）", 12, BackupCrypto.NONCE_LENGTH)
        assertEquals("认证标签必须是 128 bit", 128, BackupCrypto.TAG_LENGTH_BITS)
        assertEquals("密钥必须是 256 bit（AES-256）", 256, BackupCrypto.KEY_LENGTH_BITS)

        assertEquals(BackupCrypto.SALT_LENGTH, BackupCrypto.randomSalt().size)
        assertEquals(BackupCrypto.NONCE_LENGTH, BackupCrypto.randomNonce().size)

        val key: SecretKey = BackupCrypto.deriveKey(passphrase, BackupCrypto.randomSalt())
        assertEquals("派生出的密钥必须是 32 字节", 32, key.encoded.size)
        assertEquals("AES", key.algorithm)
    }

    @Test
    fun `同一个口令同一个盐必须派生出同一把密钥`() {
        // 反面：派生必须是**确定**的 —— 否则同一份备份自己都解不开
        val salt = BackupCrypto.randomSalt()
        val key1 = BackupCrypto.deriveKey(passphrase, salt)
        val key2 = BackupCrypto.deriveKey(passphrase, salt)
        assertArrayEquals(key1.encoded, key2.encoded)
    }

    // -----------------------------------------------------------------------
    // 6) Keystore 路径：nonce 由 Cipher 自己生成
    // -----------------------------------------------------------------------

    @Test
    fun `encryptWithGeneratedNonce 生成的 nonce 是 12 字节且能解回明文`() {
        val key = BackupCrypto.deriveKey(passphrase, BackupCrypto.randomSalt())
        val encrypted = BackupCrypto.encryptWithGeneratedNonce(plain, key)

        assertEquals("Keystore 路径的 nonce 也必须是 12 字节", 12, encrypted.nonce.size)
        assertArrayEquals(
            plain,
            BackupCrypto.decrypt(encrypted.cipherText, key, encrypted.nonce),
        )
    }

    // -----------------------------------------------------------------------
    // 7) 参数校验
    // -----------------------------------------------------------------------

    @Test
    fun `空口令被拒绝`() {
        try {
            BackupCrypto.deriveKey(CharArray(0), BackupCrypto.randomSalt())
            fail("空口令必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("口令"))
        }
    }

    @Test
    fun `空盐被拒绝`() {
        try {
            BackupCrypto.deriveKey(passphrase, ByteArray(0))
            fail("空盐必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("盐"))
        }
    }

    @Test
    fun `nonce 长度不对时被拒绝`() {
        val key = BackupCrypto.deriveKey(passphrase, BackupCrypto.randomSalt())
        try {
            BackupCrypto.encrypt(plain, key, ByteArray(8))
            fail("nonce 长度不对必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("nonce"))
        }
    }
}
