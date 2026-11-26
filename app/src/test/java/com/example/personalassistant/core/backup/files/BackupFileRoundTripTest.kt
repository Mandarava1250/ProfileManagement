package com.example.personalassistant.core.backup.files

import com.example.personalassistant.core.backup.crypto.BackupEncryption
import com.example.personalassistant.core.backup.decode.BackupPayloadDecoder
import com.example.personalassistant.core.backup.exporter.BackupExporter
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.validator.BackupValidator
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Phase 30 P7.3：附件 / 头像的**端到端往返**测试。
 *
 * 链路：
 * ```
 * 源设备 filesDir/attachments/a.jpg ─┐
 * 源设备 filesDir/avatars/b.jpg    ─┤
 *                                    ├─► BackupExporter ─► ZIP(含 files/ 区段)
 * 库里带绝对路径的 payload         ─┘
 *                                    │
 *          BackupValidator ─► ValidationBundle(含 fileBytes)
 *                                    │
 *          BackupFileRestorer ─► 本机 filesDir/attachments/a.jpg
 *                              └► payload 里的路径换成本机绝对路径
 * ```
 *
 * 不碰 Room —— 导出器直接吃 [BackupPayload]，导入侧拆成
 * 「校验 → 还原」两步，跟生产侧 [com.example.personalassistant.core.backup.importer.BackupImporter]
 * 用的是同一批组件。
 *
 * ## Phase 31 3.3：流水金额是**分**
 *
 * [TransactionEntity.amount] 是整数「分」列 —— fixture 里的 `1200L` 就是 12.0 元。
 * 这一层测的是附件往返，金额只是个陪跑的 payload，**但类型必须对**，否则编译不过。
 */
class BackupFileRoundTripTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val exporter = BackupExporter(json)
    private val validator = BackupValidator(json)

    private val attachmentBytes = "FAKE-JPEG-ATTACHMENT".toByteArray()
    private val avatarBytes = "FAKE-JPEG-AVATAR".toByteArray()

    // ⚠️ 目录必须在**方法里**算：`tempFolder.root` 在 Rule 建好之前会抛
    // 「the temporary folder has not yet been created」，字段初始化期拿不到。
    /** 源设备（本机）的 filesDir 布局 */
    private fun sourceFilesDir(): File = File(tempFolder.root, "deviceA/files")

    /** 目标设备（本机）的存储目录 */
    private fun targetAttachmentsDir(): File = File(tempFolder.root, "deviceB/files/attachments")

    private fun targetAvatarsDir(): File = File(tempFolder.root, "deviceB/files/avatars")

    private fun writeSourceFile(relDir: String, name: String, bytes: ByteArray): String {
        val dir = File(sourceFilesDir(), relDir).apply { mkdirs() }
        val file = File(dir, name)
        file.writeBytes(bytes)
        return "file://" + file.absolutePath
    }

    private fun samplePayload(): BackupPayload {
        val attachmentUri = writeSourceFile("attachments", "a.jpg", attachmentBytes)
        val avatarUri = writeSourceFile("avatars", "b.jpg", avatarBytes)
        return BackupPayload(
            userProfiles = listOf(
                UserProfileEntity(id = 1L, name = "伙伴", avatarUri = avatarUri),
            ),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = attachmentUri,
                ),
            ),
        )
    }

    private fun exportZip(payload: BackupPayload): ByteArray {
        val out = ByteArrayOutputStream()
        val result = exporter.export(payload, out, BackupEncryption.Plaintext)
        assertTrue("导出必须成功，实际=$result", result is BackupResult.Success)
        return out.toByteArray()
    }

    /** 读出 ZIP 里某个条目的字节；条目不存在返回 null */
    private fun readEntry(zipBytes: ByteArray, entryName: String): ByteArray? {
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name == entryName) return zipIn.readBytes()
                entry = zipIn.nextEntry
            }
        }
        return null
    }

    /** 读出 ZIP 里所有条目名 */
    private fun entryNames(zipBytes: ByteArray): Set<String> {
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

    // -----------------------------------------------------------------------
    // 1) 导出侧
    // -----------------------------------------------------------------------

    @Test
    fun `附件与头像文件被写进 ZIP 的 files 区段`() {
        val zipBytes = exportZip(samplePayload())

        assertArrayEquals(
            "附件内容必须原样进备份",
            attachmentBytes,
            readEntry(zipBytes, "files/attachments/a.jpg"),
        )
        assertArrayEquals(
            "头像内容必须原样进备份",
            avatarBytes,
            readEntry(zipBytes, "files/avatars/b.jpg"),
        )
    }

    @Test
    fun `ZIP 的既有结构一个字没动`() {
        val zipBytes = exportZip(samplePayload())
        val names = entryNames(zipBytes)

        assertTrue("manifest.json 必须在", names.contains("manifest.json"))
        assertTrue("checksums.json 必须在", names.contains("checksums.json"))
        assertTrue(
            "各表 JSON 必须在 data/ 下",
            names.contains("data/transactions.json") && names.contains("data/user_profiles.json"),
        )
    }

    @Test
    fun `JSON 里存的是相对路径而不是绝对路径`() {
        val zipBytes = exportZip(samplePayload())
        val transactionsJson = readEntry(zipBytes, "data/transactions.json")!!.toString(Charsets.UTF_8)

        assertTrue(
            "备份里必须写相对路径 files/attachments/a.jpg，实际=$transactionsJson",
            transactionsJson.contains("files/attachments/a.jpg"),
        )
        assertFalse(
            "绝对路径不能进备份（换台设备就失效了）",
            transactionsJson.contains(sourceFilesDir().absolutePath),
        )
    }

    @Test
    fun `没有附件时不产生 files 区段`() {
        val payload = BackupPayload(
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = null,
                ),
            ),
        )
        val names = entryNames(exportZip(payload))

        assertFalse("没有附件就不该有 files 区段", names.any { it.startsWith("files/") })
    }

    @Test
    fun `文件已丢失时 备份里不写文件条目 但路径照旧换算`() {
        // 库里引用的附件文件已经被清掉了 —— 备份必须如实反映：
        // JSON 里的路径还是相对路径（换算成功），但文件本体不在备份里。
        val payload = BackupPayload(
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = "file://" + File(sourceFilesDir(), "attachments/gone.jpg").absolutePath,
                ),
            ),
        )
        val zipBytes = exportZip(payload)

        assertEquals(
            "文件没了就不该有条目",
            null,
            readEntry(zipBytes, "files/attachments/gone.jpg"),
        )
        val transactionsJson = readEntry(zipBytes, "data/transactions.json")!!.toString(Charsets.UTF_8)
        assertTrue(
            "路径照旧换算成相对路径",
            transactionsJson.contains("files/attachments/gone.jpg"),
        )
    }

    // -----------------------------------------------------------------------
    // 2) 导入侧
    // -----------------------------------------------------------------------

    @Test
    fun `导入后附件与头像都还在本机`() {
        val zipBytes = exportZip(samplePayload())

        // 校验（生产侧同款：校验器把 files/ 区段一起抽出来）
        val bundle = when (val result = validator.validateAndExtract(ZipInputStream(ByteArrayInputStream(zipBytes)))) {
            is BackupResult.Failure -> throw AssertionError("校验必须通过：$result")
            is BackupResult.Success -> result.value
        }

        assertEquals("校验器要抽出 2 个文件", 2, bundle.fileBytes.size)
        assertTrue(bundle.fileBytes.containsKey("files/attachments/a.jpg"))
        assertTrue(bundle.fileBytes.containsKey("files/avatars/b.jpg"))

        // 还原（生产侧同款：BackupFileRestorer）
        val restorer = BackupFileRestorer(targetAttachmentsDir(), targetAvatarsDir())
        val decoded = BackupPayloadDecoder.decode(bundle.tableBytes, json)
        val restored = restorer.restore(bundle.fileBytes, decoded)

        // 文件真的落盘了
        val restoredAttachment = File(targetAttachmentsDir(), "a.jpg")
        val restoredAvatar = File(targetAvatarsDir(), "b.jpg")
        assertTrue("附件必须落盘：${restoredAttachment.absolutePath}", restoredAttachment.isFile)
        assertTrue("头像必须落盘：${restoredAvatar.absolutePath}", restoredAvatar.isFile)
        assertArrayEquals(attachmentBytes, restoredAttachment.readBytes())
        assertArrayEquals(avatarBytes, restoredAvatar.readBytes())

        // 路径换成本机绝对路径
        assertEquals(
            "file://" + restoredAttachment.absolutePath,
            restored.transactions.single().attachmentUri,
        )
        assertEquals(
            "file://" + restoredAvatar.absolutePath,
            restored.userProfiles.single().avatarUri,
        )
    }

    @Test
    fun `往返一次 库里的路径指向本机真实存在的文件`() {
        val zipBytes = exportZip(samplePayload())

        val bundle = when (val result = validator.validateAndExtract(ZipInputStream(ByteArrayInputStream(zipBytes)))) {
            is BackupResult.Failure -> throw AssertionError("校验必须通过：$result")
            is BackupResult.Success -> result.value
        }
        val restorer = BackupFileRestorer(targetAttachmentsDir(), targetAvatarsDir())
        val restored = restorer.restore(
            bundle.fileBytes,
            BackupPayloadDecoder.decode(bundle.tableBytes, json),
        )

        // 库里存的路径 → 去掉 file:// 前缀 → 就是一个真实存在的文件
        val attachmentPath = restored.transactions.single().attachmentUri!!.removePrefix("file://")
        val avatarPath = restored.userProfiles.single().avatarUri!!.removePrefix("file://")

        assertTrue("附件路径必须指向真实文件：$attachmentPath", File(attachmentPath).isFile)
        assertTrue("头像路径必须指向真实文件：$avatarPath", File(avatarPath).isFile)
    }

    @Test
    fun `老备份的绝对路径不会被换算`() {
        // 造一份「老格式」的 JSON：attachmentUri 是绝对路径
        val legacyUri = "file:///data/user/0/other-device/files/attachments/old.jpg"
        val tableBytes = mapOf(
            "transactions" to (
                "[{\"id\":1,\"amount\":12.0,\"type\":0,\"categoryId\":1,\"date\":1," +
                    "\"attachmentUri\":\"$legacyUri\"}]"
                ).toByteArray(Charsets.UTF_8),
        )

        val restorer = BackupFileRestorer(targetAttachmentsDir(), targetAvatarsDir())
        val restored = restorer.restore(emptyMap(), BackupPayloadDecoder.decode(tableBytes, json))

        assertEquals(
            "老备份的绝对路径必须原样保留",
            legacyUri,
            restored.transactions.single().attachmentUri,
        )
    }

    @Test
    fun `备份里带了但库里没引用的文件 会落盘成孤儿文件`() {
        // 这就是「备份里有、库里没有」那一路：备份带了一个没人引用的附件，
        // 导入后它落在磁盘上、库里没有对应记录 → 孤儿文件。
        val zipBytes = exportZip(samplePayload())
        val bundle = when (val result = validator.validateAndExtract(ZipInputStream(ByteArrayInputStream(zipBytes)))) {
            is BackupResult.Failure -> throw AssertionError("校验必须通过：$result")
            is BackupResult.Success -> result.value
        }

        // 手动追加一个没人引用的文件条目
        val extra = mapOf("files/attachments/orphan.jpg" to "ORPHAN".toByteArray())
        val restorer = BackupFileRestorer(targetAttachmentsDir(), targetAvatarsDir())
        restorer.restoreFiles(bundle.fileBytes + extra)

        assertTrue(
            "没人引用的文件也会落盘（它来自备份）",
            File(targetAttachmentsDir(), "orphan.jpg").isFile,
        )
    }
}
