package com.example.personalassistant.core.backup.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Phase 30 P7.3：加密备份的**外层容器格式**单元测试。
 *
 * 容器 = 明文 ZIP 外面再包一层：
 * ```
 * 偏移  长度  内容
 * 0     8     魔数 "CYRNBK01"
 * 8     1     容器版本（当前 = 1）
 * 9     4     KDF 迭代数（Int，0 = 设备密钥模式）
 * 13    16    盐
 * 29    12    nonce
 * 41    4     密文长度（Int）
 * 45    N     密文 + 16 字节 GCM 认证标签
 * ```
 *
 * ## 为什么容器层要单独测
 * 容器是**磁盘格式** —— 一旦发出去就不能随便改。
 * 所以这里把「每个字节偏移」「每个字段的含义」「每种损坏形态的拒绝行为」都钉死：
 * 将来有人改布局，这条测试会立刻炸，而不是让老备份集体打不开。
 */
class BackupContainerTest {

    private val passphrase = "correct horse battery staple".toCharArray()

    /** 造一个最小的明文 ZIP（当老备份用） */
    private fun plainZipBytes(): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zipOut ->
            zipOut.putNextEntry(ZipEntry("manifest.json"))
            zipOut.write("{}".toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
            zipOut.putNextEntry(ZipEntry("data/tasks.json"))
            zipOut.write("[]".toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
        }
        return buffer.toByteArray()
    }

    // -----------------------------------------------------------------------
    // 1) 魔数识别
    // -----------------------------------------------------------------------

    @Test
    fun `明文 ZIP 不被识别成容器`() {
        assertFalse(
            "老备份是纯 ZIP，绝不能被误判成加密容器（否则老备份集体打不开）",
            BackupContainer.isEncrypted(plainZipBytes()),
        )
    }

    @Test
    fun `容器能被识别`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        assertTrue(BackupContainer.isEncrypted(container))
    }

    @Test
    fun `空数组与短字节都不被识别成容器`() {
        assertFalse(BackupContainer.isEncrypted(ByteArray(0)))
        assertFalse(BackupContainer.isEncrypted(ByteArray(4)))
        assertFalse(BackupContainer.isEncrypted("CYRNBK".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun `魔数只差一个字节就不是容器`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val broken = container.copyOf()
        broken[0] = 'X'.code.toByte()
        assertFalse(BackupContainer.isEncrypted(broken))
    }

    // -----------------------------------------------------------------------
    // 2) 往返
    // -----------------------------------------------------------------------

    @Test
    fun `容器往返 明文 ZIP 一致`() {
        val plain = plainZipBytes()
        val salt = BackupCrypto.randomSalt()
        val nonce = BackupCrypto.randomNonce()
        val key = BackupCrypto.deriveKey(passphrase, salt)

        val container = BackupContainer.wrap(plain, salt, BackupCrypto.KDF_ITERATIONS, nonce, key)
        val header = BackupContainer.readHeader(container)
        val restored = BackupContainer.unwrap(container, key)

        assertArrayEquals("解密回来的 ZIP 必须与原 ZIP 逐字节一致", plain, restored)
        assertEquals(BackupCrypto.KDF_ITERATIONS, header.iterations)
        assertTrue(header.usesPassphrase)
    }

    @Test
    fun `wrapWithPassphrase 往返一致`() {
        val plain = plainZipBytes()
        val container = BackupContainer.wrapWithPassphrase(plain, passphrase)
        val header = BackupContainer.readHeader(container)

        val key = BackupCrypto.deriveKey(passphrase, header.salt, header.iterations)
        assertArrayEquals(plain, BackupContainer.unwrap(container, key))
    }

    @Test
    fun `设备密钥模式 迭代数为 0 且盐全 0`() {
        val plain = plainZipBytes()
        // 测试里用一把普通 AES 密钥代替 Keystore 密钥（JVM 上没有 Keystore）
        val deviceKey: SecretKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

        val container = BackupContainer.wrapWithDeviceKey(plain, deviceKey)
        val header = BackupContainer.readHeader(container)

        assertEquals(
            "设备密钥模式不做 KDF，迭代数必须写 0（读取端靠它分流）",
            BackupContainer.DEVICE_KEY_ITERATIONS,
            header.iterations,
        )
        assertFalse("迭代数为 0 → 不是口令模式", header.usesPassphrase)
        assertArrayEquals(
            "设备密钥模式不参与 KDF，盐字段必须全 0",
            ByteArray(BackupContainer.SALT_LENGTH),
            header.salt,
        )
        assertArrayEquals("设备密钥模式也能解回明文", plain, BackupContainer.unwrap(container, deviceKey))
    }

    @Test
    fun `同一份明文两次包容器 结果不同`() {
        val plain = plainZipBytes()
        val first = BackupContainer.wrapWithPassphrase(plain, passphrase)
        val second = BackupContainer.wrapWithPassphrase(plain, passphrase)

        assertFalse(
            "每次导出都要用全新的盐 + nonce，容器字节不能一样",
            first.contentEquals(second),
        )
        assertFalse(
            "两次的盐不能相同",
            BackupContainer.readHeader(first).salt.contentEquals(BackupContainer.readHeader(second).salt),
        )
        assertFalse(
            "两次的 nonce 不能相同",
            BackupContainer.readHeader(first).nonce.contentEquals(BackupContainer.readHeader(second).nonce),
        )
    }

    // -----------------------------------------------------------------------
    // 3) 头部字段
    // -----------------------------------------------------------------------

    @Test
    fun `头部字段位置与含义正确`() {
        val plain = plainZipBytes()
        val salt = BackupCrypto.randomSalt()
        val nonce = BackupCrypto.randomNonce()
        val key = BackupCrypto.deriveKey(passphrase, salt)
        val container = BackupContainer.wrap(plain, salt, BackupCrypto.KDF_ITERATIONS, nonce, key)

        val header = BackupContainer.readHeader(container)

        assertEquals("容器版本", 1, header.version)
        assertEquals("KDF 迭代数", BackupCrypto.KDF_ITERATIONS, header.iterations)
        assertEquals("盐长度", BackupContainer.SALT_LENGTH, header.salt.size)
        assertEquals("nonce 长度", BackupContainer.NONCE_LENGTH, header.nonce.size)
        assertArrayEquals("盐必须原样写进头里", salt, header.salt)
        assertArrayEquals("nonce 必须原样写进头里", nonce, header.nonce)

        // 密文长度 = 实际密文 + 16 字节 GCM 认证标签
        assertEquals(
            "密文长度字段必须等于实际长度",
            container.size - BackupContainer.HEADER_SIZE,
            header.cipherLength,
        )
        assertEquals(
            "密文长度 = 明文长度 + 16 字节认证标签",
            plain.size + 16,
            header.cipherLength,
        )
    }

    @Test
    fun `头部固定长度是 45 字节`() {
        assertEquals(45, BackupContainer.HEADER_SIZE)
        assertEquals(8, BackupContainer.MAGIC_LENGTH)
        assertEquals(1, BackupContainer.VERSION)
    }

    @Test
    fun `魔数内容是 CYRNBK01`() {
        assertArrayEquals(
            "CYRNBK01".toByteArray(Charsets.US_ASCII),
            BackupContainer.MAGIC,
        )
    }

    // -----------------------------------------------------------------------
    // 4) 损坏的容器必须被识别出来（不能当成正常容器解）
    // -----------------------------------------------------------------------

    @Test
    fun `截断的容器 不能当成正常容器解`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val truncated = container.copyOf(container.size - 10)

        // 头还在 → 会被识别成容器（这是对的：分流只认魔数）
        assertTrue(BackupContainer.isEncrypted(truncated))
        // 但解不开 —— 长度对不上必须报错，而不是解出半截数据
        try {
            BackupContainer.readHeader(truncated)
            fail("截断的容器必须被 readHeader 拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("密文长度"))
        }
    }

    @Test
    fun `密文长度字段被改大 必须被拒绝`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val broken = container.copyOf()
        // 偏移 41..44 是密文长度（Int，大端）
        broken[41] = 0x7F
        try {
            BackupContainer.readHeader(broken)
            fail("密文长度与实际不符必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("密文长度"))
        }
    }

    @Test
    fun `密文长度字段被改小 必须被拒绝`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val broken = container.copyOf()
        broken[44] = 0x01
        try {
            BackupContainer.readHeader(broken)
            fail("密文长度与实际不符必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("密文长度"))
        }
    }

    @Test
    fun `版本字节不对 必须被拒绝`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val broken = container.copyOf()
        broken[8] = 99 // 版本字节（偏移 8）

        try {
            BackupContainer.readHeader(broken)
            fail("不支持的容器版本必须被拒绝（不能猜着解）")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("版本"))
        }
    }

    @Test
    fun `魔数不对 必须被拒绝`() {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val broken = container.copyOf()
        broken[0] = 'X'.code.toByte()

        try {
            BackupContainer.readHeader(broken)
            fail("魔数不对必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("魔数"))
        }
    }

    @Test
    fun `长度不足一个头部 必须被拒绝`() {
        try {
            BackupContainer.readHeader(ByteArray(BackupContainer.HEADER_SIZE - 1))
            fail("头部都不全必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("容器长度不足"))
        }
    }

    @Test
    fun `nonce 长度不对时 wrap 被拒绝`() {
        val key = BackupCrypto.deriveKey(passphrase, BackupCrypto.randomSalt())
        try {
            BackupContainer.wrap(
                plain = plainZipBytes(),
                salt = BackupCrypto.randomSalt(),
                iterations = BackupCrypto.KDF_ITERATIONS,
                nonce = ByteArray(8),
                key = key,
            )
            fail("nonce 长度不对必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("nonce"))
        }
    }

    @Test
    fun `盐长度不对时 wrap 被拒绝`() {
        val key = BackupCrypto.deriveKey(passphrase, BackupCrypto.randomSalt())
        try {
            BackupContainer.wrapCipherText(
                cipherText = ByteArray(32),
                salt = ByteArray(8),
                iterations = BackupCrypto.KDF_ITERATIONS,
                nonce = BackupCrypto.randomNonce(),
            )
            fail("盐长度不对必须被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("盐"))
        }
    }
}
