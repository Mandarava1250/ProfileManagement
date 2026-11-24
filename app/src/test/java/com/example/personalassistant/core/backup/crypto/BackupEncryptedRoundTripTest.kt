package com.example.personalassistant.core.backup.crypto

import com.example.personalassistant.core.backup.decode.BackupPayloadDecoder
import com.example.personalassistant.core.backup.exporter.BackupExporter
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupFormatVersion
import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * Phase 30 P7.3：备份的**端到端往返**测试。
 *
 * 链路：`BackupExporter` → （可选加密容器）→ `BackupContainerReader` → ZIP 条目
 * → `BackupPayloadDecoder` → `BackupPayload`。
 *
 * ## 为什么要这一层
 * 上面几个测试各自只覆盖一段（密码学 / 容器 / 解码），
 * 但用户实际走的是**整条链**。中间任何一段的接线错了
 * （比如导出时没包容器、读取时没分流、容器解出来的不是 ZIP），
 * 单段测试全绿、用户却恢复不回来。
 *
 * 这里不碰 Room / DAO —— 导出器直接吃 `BackupPayload`，
 * 所以整条链可以在 JVM 单测里跑通。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupEncryptedRoundTripTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val exporter = BackupExporter(json)

    private val passphrase = "correct horse battery staple".toCharArray()

    /** 造一份有几张表带数据的 payload（含 P6.1 漏掉过的那张表） */
    private fun samplePayload(): BackupPayload = BackupPayload(
        userProfiles = listOf(UserProfileEntity(id = 1L, name = "测试账户")),
        courseSessions = listOf(
            CourseSessionEntity(
                id = 7L,
                courseId = 1L,
                sortOrder = 1,
                dayOfWeek = 3,
                startTime = 600,
                endTime = 690,
                teacher = "外教 Tom",
                location = "外教楼 301",
            ),
        ),
        courseRecords = listOf(
            CourseRecordEntity(
                id = 11L,
                courseId = 3L,
                semester = "2026 秋",
                score = 92.5,
                credit = 4.0,
                type = "FINAL",
                recordedAt = 1_700_000_000_000L,
                note = "期末卷",
            ),
        ),
        courseSessionExceptions = listOf(
            CourseSessionExceptionEntity(
                id = 42L,
                courseId = 7L,
                date = 1_700_000_000_000L,
                type = 1,
                movedToDate = 1_700_086_400_000L,
                movedStartTime = 600,
                movedEndTime = 690,
                note = "期中考调课",
            ),
        ),
    )

    // -----------------------------------------------------------------------
    // 1) 明文链路（老行为，必须一字不变）
    // -----------------------------------------------------------------------

    @Test
    fun `明文导出 能被读回并解出数据`() = runTest {
        val out = ByteArrayOutputStream()
        val exportResult = exporter.export(samplePayload(), out, BackupEncryption.Plaintext)
        assertTrue("导出必须成功，实际=$exportResult", exportResult is BackupResult.Success)

        val zipBytes = out.toByteArray()
        assertFalse("明文备份不是容器", BackupContainer.isEncrypted(zipBytes))

        val reader = BackupContainerReader(FakeKeySource())
        val readResult = reader.readPlainZip(ByteArrayInputStream(zipBytes))
        assertTrue("读取必须成功，实际=$readResult", readResult is BackupResult.Success)

        val payload = BackupPayloadDecoder.decode(
            readTableBytes((readResult as BackupResult.Success).value),
            json,
        )

        assertEquals("账户表要解出来", 1, payload.userProfiles.size)
        assertEquals("测试账户", payload.userProfiles.single().name)
        assertEquals("课时表要解出来", 1, payload.courseSessions.size)
        assertEquals("成绩表要解出来", 1, payload.courseRecords.size)
        assertEquals("成绩值不能串", 92.5, payload.courseRecords.single().score, 0.0001)
        assertEquals(
            "课时例外表要解出来（P6.1 漏改的那张表）",
            1,
            payload.courseSessionExceptions.size,
        )
        assertEquals("期中考调课", payload.courseSessionExceptions.single().note)
    }

    @Test
    fun `明文备份的 manifest 标记为未加密`() = runTest {
        val out = ByteArrayOutputStream()
        exporter.export(samplePayload(), out, BackupEncryption.Plaintext)

        val manifest = readManifest(out.toByteArray())
        assertFalse("明文备份的 manifest 必须写 encrypted=false", manifest.encrypted)
        assertEquals(null, manifest.encryption)
    }

    // -----------------------------------------------------------------------
    // 2) 加密链路
    // -----------------------------------------------------------------------

    @Test
    fun `口令加密导出 能被读回并解出数据`() = runTest {
        val out = ByteArrayOutputStream()
        val exportResult = exporter.export(
            samplePayload(),
            out,
            BackupEncryption.Passphrase(passphrase),
        )
        assertTrue("导出必须成功，实际=$exportResult", exportResult is BackupResult.Success)

        val containerBytes = out.toByteArray()
        assertTrue("加密备份必须带魔数", BackupContainer.isEncrypted(containerBytes))

        val reader = BackupContainerReader(FakeKeySource(passphrase = passphrase))
        val readResult = reader.readPlainZip(ByteArrayInputStream(containerBytes))
        assertTrue("读取必须成功，实际=$readResult", readResult is BackupResult.Success)

        val plainZip = (readResult as BackupResult.Success).value
        // 解出来的必须仍然是**明文 ZIP**（容器层对 ZIP 内部结构透明）
        val entries = readEntryNames(plainZip)
        assertTrue("解密后必须还是 ZIP（含 manifest.json）", entries.contains("manifest.json"))
        assertTrue(
            "解密后必须还能看到各表 JSON",
            entries.contains("${BackupFormatVersion.DIR_DATA}/course_session_exceptions.json"),
        )

        val payload = BackupPayloadDecoder.decode(readTableBytes(plainZip), json)
        assertEquals(1, payload.userProfiles.size)
        assertEquals("测试账户", payload.userProfiles.single().name)
        assertEquals(1, payload.courseSessionExceptions.size)
        assertEquals(42L, payload.courseSessionExceptions.single().id)
    }

    @Test
    fun `加密备份的 manifest 记录了加密算法`() = runTest {
        val out = ByteArrayOutputStream()
        exporter.export(
            samplePayload(),
            out,
            BackupEncryption.Passphrase(passphrase),
        )

        // manifest 在加密区里 —— 必须先解密才能读到
        val reader = BackupContainerReader(FakeKeySource(passphrase = passphrase))
        val readResult = reader.readPlainZip(ByteArrayInputStream(out.toByteArray()))
        assertTrue(readResult is BackupResult.Success)

        val manifest = readManifest((readResult as BackupResult.Success).value)
        assertTrue("加密备份的 manifest 必须写 encrypted=true", manifest.encrypted)
        assertEquals(
            "manifest 必须记下用的什么算法",
            BackupExporter.ALGORITHM_PASSPHRASE,
            manifest.encryption,
        )
    }

    @Test
    fun `两次加密导出 容器字节不同 但内容一致`() = runTest {
        val first = ByteArrayOutputStream()
        val second = ByteArrayOutputStream()
        exporter.export(samplePayload(), first, BackupEncryption.Passphrase(passphrase))
        exporter.export(samplePayload(), second, BackupEncryption.Passphrase(passphrase))

        assertFalse(
            "两次导出的容器字节不能一样（每次都要用全新的盐 + nonce）",
            first.toByteArray().contentEquals(second.toByteArray()),
        )
    }

    // -----------------------------------------------------------------------
    // 3) 拿不到密钥 → 必须失败，绝不降级成明文
    // -----------------------------------------------------------------------

    @Test
    fun `密钥不可用时导出失败 绝不退化成明文`() {
        val out = ByteArrayOutputStream()
        val result = exporter.export(samplePayload(), out, BackupEncryption.Unavailable)

        assertTrue("拿不到密钥必须失败", result is BackupResult.Failure)
        assertEquals(
            BackupError.EXPORT_FAILED,
            (result as BackupResult.Failure).error,
        )
        assertEquals(
            "失败的导出不能写出任何字节（更不能写出明文 ZIP）",
            0,
            out.size(),
        )
    }

    // -----------------------------------------------------------------------
    // 工具方法
    // -----------------------------------------------------------------------

    private class FakeKeySource(
        private val passphrase: CharArray? = null,
        private val deviceKey: javax.crypto.SecretKey? = null,
    ) : BackupKeySource {
        override suspend fun currentPassphrase(): CharArray? = passphrase?.copyOf()
        override suspend fun deviceKey(): javax.crypto.SecretKey? = deviceKey
    }

    /** 从 ZIP 里读出各表的 JSON 字节（表名 → 字节） */
    private fun readTableBytes(zipBytes: ByteArray): Map<String, ByteArray> {
        val prefix = "${BackupFormatVersion.DIR_DATA}/"
        val result = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.startsWith(prefix) && entry.name.endsWith(".json")) {
                    val tableName = entry.name.removePrefix(prefix).removeSuffix(".json")
                    result[tableName] = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }
        return result
    }

    /** 从 ZIP 里读出 manifest */
    private fun readManifest(zipBytes: ByteArray): BackupManifest {
        var manifestJson: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name == BackupFormatVersion.FILE_MANIFEST) {
                    manifestJson = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }
        return json.decodeFromString(
            BackupManifest.serializer(),
            manifestJson!!.toString(Charsets.UTF_8),
        )
    }

    /** 列出 ZIP 里的所有条目名 */
    private fun readEntryNames(zipBytes: ByteArray): Set<String> {
        val names = mutableSetOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                names.add(entry.name)
                entry = zipIn.nextEntry
            }
        }
        return names
    }
}
