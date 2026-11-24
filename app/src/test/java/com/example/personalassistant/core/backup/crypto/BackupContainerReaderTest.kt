package com.example.personalassistant.core.backup.crypto

import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Phase 30 P7.3：备份文件的**统一读取入口**单元测试。
 *
 * [BackupContainerReader.readPlainZip] 是两条读路径（整表替换 / 预览后导入）
 * 共用的唯一入口 —— 它负责「明文还是密文」的分流与解密。
 *
 * ## 这里最要紧的两条
 * 1. **明文老备份必须原样透传** —— 一个字节都不许动。老备份是用户已经躺在
 *    手机里的东西，容器层一改就全打不开。
 * 2. **失败必须分清「你得给我口令」和「你给的口令不对」** —— 这两种情况
 *    给用户的提示完全不同，混成一个错误码就等于让用户瞎试。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupContainerReaderTest {

    private val passphrase = "correct horse battery staple".toCharArray()

    /** 假的密钥来源：口令 / 设备密钥都能塞进来 */
    private class FakeKeySource(
        private val passphrase: CharArray? = null,
        private val deviceKey: SecretKey? = null,
    ) : BackupKeySource {
        override suspend fun currentPassphrase(): CharArray? = passphrase?.copyOf()
        override suspend fun deviceKey(): SecretKey? = deviceKey
    }

    private fun plainZipBytes(): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zipOut ->
            zipOut.putNextEntry(ZipEntry("manifest.json"))
            zipOut.write("{}".toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
        }
        return buffer.toByteArray()
    }

    // -----------------------------------------------------------------------
    // 1) 明文老备份兼容
    // -----------------------------------------------------------------------

    @Test
    fun `明文老备份 原样透传 一个字节都不改`() = runTest {
        val plain = plainZipBytes()
        // 就算这台设备有密钥，明文备份也不能被「顺手加密/解密」——
        // 密钥来源传 null，验证明文路径压根不碰密钥
        val reader = BackupContainerReader(FakeKeySource())

        val result = reader.readPlainZip(ByteArrayInputStream(plain))

        assertTrue("明文备份必须读成功，实际=$result", result is BackupResult.Success)
        assertArrayEquals(
            "明文老备份必须逐字节原样返回（容器层对它完全透明）",
            plain,
            (result as BackupResult.Success).value,
        )
    }

    @Test
    fun `空文件 走明文分支 原样返回空字节`() = runTest {
        val reader = BackupContainerReader(FakeKeySource())
        val result = reader.readPlainZip(ByteArrayInputStream(ByteArray(0)))
        // 空文件不是容器 → 走明文分支 → 原样返回（后续由 ZIP 校验去拒绝它）
        assertTrue(result is BackupResult.Success)
        assertEquals(0, (result as BackupResult.Success).value.size)
    }

    // -----------------------------------------------------------------------
    // 2) 加密容器解密
    // -----------------------------------------------------------------------

    @Test
    fun `加密容器 能被解密回明文 ZIP`() = runTest {
        val plain = plainZipBytes()
        val container = BackupContainer.wrapWithPassphrase(plain, passphrase)

        val reader = BackupContainerReader(FakeKeySource(passphrase = passphrase))
        val result = reader.readPlainZip(ByteArrayInputStream(container))

        assertTrue("解密必须成功，实际=$result", result is BackupResult.Success)
        assertArrayEquals(
            "解密结果必须与原 ZIP 一致",
            plain,
            (result as BackupResult.Success).value,
        )
    }

    @Test
    fun `设备密钥模式的容器 能被解密回明文 ZIP`() = runTest {
        val plain = plainZipBytes()
        val deviceKey: SecretKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        val container = BackupContainer.wrapWithDeviceKey(plain, deviceKey)

        val reader = BackupContainerReader(FakeKeySource(deviceKey = deviceKey))
        val result = reader.readPlainZip(ByteArrayInputStream(container))

        assertTrue("解密必须成功，实际=$result", result is BackupResult.Success)
        assertArrayEquals(plain, (result as BackupResult.Success).value)
    }

    // -----------------------------------------------------------------------
    // 3) 错误码分流
    // -----------------------------------------------------------------------

    @Test
    fun `没有口令时 报 PASSPHRASE_REQUIRED`() = runTest {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        // 这台设备没有口令（比如备份是别的设备做的）
        val reader = BackupContainerReader(FakeKeySource())

        val result = reader.readPlainZip(ByteArrayInputStream(container))

        assertTrue(result is BackupResult.Failure)
        assertEquals(
            "没有可用口令 → 必须报 PASSPHRASE_REQUIRED（提示用户去输口令）",
            BackupError.PASSPHRASE_REQUIRED,
            (result as BackupResult.Failure).error,
        )
    }

    @Test
    fun `口令不对时 报 DECRYPT_FAILED`() = runTest {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val reader = BackupContainerReader(FakeKeySource(passphrase = "wrong".toCharArray()))

        val result = reader.readPlainZip(ByteArrayInputStream(container))

        assertTrue(result is BackupResult.Failure)
        assertEquals(
            "口令不对 → 必须报 DECRYPT_FAILED（提示用户口令错了，不是让他输口令）",
            BackupError.DECRYPT_FAILED,
            (result as BackupResult.Failure).error,
        )
    }

    @Test
    fun `设备密钥模式下没有设备密钥 报 PASSPHRASE_REQUIRED`() = runTest {
        val deviceKey: SecretKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
        val container = BackupContainer.wrapWithDeviceKey(plainZipBytes(), deviceKey)
        // 换了一台设备 → 没有那把不可导出的密钥
        val reader = BackupContainerReader(FakeKeySource(passphrase = passphrase))

        val result = reader.readPlainZip(ByteArrayInputStream(container))

        assertTrue(result is BackupResult.Failure)
        assertEquals(
            BackupError.PASSPHRASE_REQUIRED,
            (result as BackupResult.Failure).error,
        )
    }

    @Test
    fun `容器头损坏 报 INVALID_ZIP`() = runTest {
        val container = BackupContainer.wrapWithPassphrase(plainZipBytes(), passphrase)
        val broken = container.copyOf(container.size - 8)
        val reader = BackupContainerReader(FakeKeySource(passphrase = passphrase))

        val result = reader.readPlainZip(ByteArrayInputStream(broken))

        assertTrue(result is BackupResult.Failure)
        assertEquals(
            "容器头损坏 → 报 INVALID_ZIP（不是口令问题）",
            BackupError.INVALID_ZIP,
            (result as BackupResult.Failure).error,
        )
    }
}
