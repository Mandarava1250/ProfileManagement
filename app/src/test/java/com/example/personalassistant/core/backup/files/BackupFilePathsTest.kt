package com.example.personalassistant.core.backup.files

import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.StoredAttachmentCodec
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.task.data.local.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Phase 30 P7.3：附件 / 头像路径换算的单元测试。
 *
 * 这一层是 P7.2 的**地基** —— 换算错了，备份里的附件就指向空气，
 * 而这种错误在编译期和运行期都看不出来（只是一个字符串）。
 *
 * ## 覆盖的三件事
 * 1. **绝对路径 → 相对路径**（导出侧）
 * 2. **相对路径 → 绝对路径**（导入侧）与**新老备份分流**
 * 3. **路径穿越防护**（备份是外部输入）
 *
 * ## Phase 31 3.3：流水金额是**分**
 *
 * [TransactionEntity.amount] 是整数「分」列 —— fixture 里的 `1200L` 就是 12.0 元。
 * 这一层测的是路径，金额只是个陪跑的 payload，**但类型必须对**，否则编译不过。
 */
class BackupFilePathsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ⚠️ 目录必须在**方法里**算：`tempFolder.root` 在 Rule 建好之前会抛
    // 「the temporary folder has not yet been created」，字段初始化期拿不到。
    private fun attachmentsDir(): File = File(tempFolder.root, "files/attachments")

    private fun avatarsDir(): File = File(tempFolder.root, "files/avatars")

    private fun uriOf(dir: File, name: String): String = "file://" + File(dir, name).absolutePath

    // -----------------------------------------------------------------------
    // 1) 绝对路径 → 相对路径
    // -----------------------------------------------------------------------

    @Test
    fun `附件绝对路径转成相对路径`() {
        val uri = uriOf(attachmentsDir(), "a.jpg")
        assertEquals("files/attachments/a.jpg", BackupFilePaths.toRelativePath(uri))
    }

    @Test
    fun `头像绝对路径转成相对路径`() {
        val uri = uriOf(avatarsDir(), "b.jpg")
        assertEquals("files/avatars/b.jpg", BackupFilePaths.toRelativePath(uri))
    }

    @Test
    fun `不是附件或头像目录的文件不被换算`() {
        val other = File(tempFolder.root, "files/others/c.jpg")
        assertNull(
            "不在 attachments / avatars 目录下的文件不该进备份的文件区段",
            BackupFilePaths.toRelativePath(uriOf(other, "c.jpg")),
        )
    }

    @Test
    fun `不是 file URI 的不被换算`() {
        assertNull(BackupFilePaths.toRelativePath("content://media/1"))
        assertNull(BackupFilePaths.toRelativePath("files/attachments/a.jpg"))
    }

    @Test
    fun `只有目录没有文件名时不被换算`() {
        assertNull(BackupFilePaths.toRelativePath(uriOf(attachmentsDir(), "")))
    }

    // -----------------------------------------------------------------------
    // 2) 相对路径 → 绝对路径
    // -----------------------------------------------------------------------

    @Test
    fun `相对路径解析出类别与文件名`() {
        val parsed = BackupFilePaths.parseRelativePath("files/attachments/a.jpg")
        assertNotNull(parsed)
        assertEquals(BackupFilePaths.FileKind.ATTACHMENTS, parsed!!.kind)
        assertEquals("a.jpg", parsed.fileName)

        val avatar = BackupFilePaths.parseRelativePath("files/avatars/b.jpg")
        assertNotNull(avatar)
        assertEquals(BackupFilePaths.FileKind.AVATARS, avatar!!.kind)
        assertEquals("b.jpg", avatar.fileName)
    }

    @Test
    fun `非法的相对路径一律被拒绝`() {
        listOf(
            "files/attachments/../../databases/app.db", // 路径穿越
            "files/attachments/sub/dir.jpg",           // 多级目录
            "files/attachments/..",                     // 上级目录
            "files/attachments/.",                      // 当前目录
            "files/attachments/",                       // 空文件名
            "files/others/a.jpg",                       // 未知目录
            "data/a.jpg",                               // 不是 files 区段
            "files",                                    // 没有子目录
            "",
        ).forEach { path ->
            assertNull("路径 `$path` 必须被拒绝", BackupFilePaths.parseRelativePath(path))
        }
    }

    @Test
    fun `反斜杠文件名被拒绝`() {
        assertNull(BackupFilePaths.parseRelativePath("files/attachments/a\\b.jpg"))
    }

    // -----------------------------------------------------------------------
    // 3) 新老备份分流
    // -----------------------------------------------------------------------

    @Test
    fun `绝对路径被识别为绝对路径`() {
        assertTrue(BackupFilePaths.looksAbsolute(uriOf(attachmentsDir(), "a.jpg")))
        assertTrue(BackupFilePaths.looksAbsolute("/data/user/0/x/files/attachments/a.jpg"))
        assertTrue(BackupFilePaths.looksAbsolute("content://media/1"))
    }

    @Test
    fun `相对路径不被识别为绝对路径`() {
        assertFalse(BackupFilePaths.looksAbsolute("files/attachments/a.jpg"))
        assertFalse(BackupFilePaths.looksAbsolute("files/avatars/b.jpg"))
    }

    @Test
    fun `导出侧把绝对路径换成相对路径`() {
        val payload = BackupPayload(
            userProfiles = listOf(
                UserProfileEntity(id = 1L, name = "伙伴", avatarUri = uriOf(avatarsDir(), "b.jpg")),
            ),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = uriOf(attachmentsDir(), "a.jpg"),
                ),
            ),
        )

        val relative = BackupFilePayloadMapper.toRelative(payload)

        assertEquals("files/attachments/a.jpg", relative.transactions.single().attachmentUri)
        assertEquals("files/avatars/b.jpg", relative.userProfiles.single().avatarUri)
        // 其它字段一个都不许动
        // Phase 31 3.3：金额是整数**分**（Long）—— Long 没有「带 delta」的重载，直接比。
        // 期望值用 1200L（= 12.00 元），与上面构造时写进去的 amount 同值：
        // 这条断言守的是「路径换算不许顺手改金额」，不是金额的换算规则。
        assertEquals(1200L, relative.transactions.single().amount)
        assertEquals("伙伴", relative.userProfiles.single().name)
    }

    @Test
    fun `导入侧把相对路径换成本机绝对路径`() {
        val payload = BackupPayload(
            userProfiles = listOf(
                UserProfileEntity(id = 1L, name = "伙伴", avatarUri = "files/avatars/b.jpg"),
            ),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = "files/attachments/a.jpg",
                ),
            ),
        )

        val local = BackupFilePayloadMapper.toLocal(payload, attachmentsDir(), avatarsDir())

        assertEquals(
            uriOf(attachmentsDir(), "a.jpg"),
            local.transactions.single().attachmentUri,
        )
        assertEquals(
            uriOf(avatarsDir(), "b.jpg"),
            local.userProfiles.single().avatarUri,
        )
    }

    @Test
    fun `老备份的绝对路径原样保留`() {
        // 老备份（formatVersion ≤ 5）里存的是**来源设备**的绝对路径，
        // 而且老备份本来就没带文件 —— 换算只会得到一个同样不存在的路径。
        val legacyUri = "file:///data/user/0/other-device/files/attachments/a.jpg"
        val payload = BackupPayload(
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = legacyUri,
                ),
            ),
        )

        val local = BackupFilePayloadMapper.toLocal(payload, attachmentsDir(), avatarsDir())

        assertEquals(
            "老备份的绝对路径必须原样保留（库里永远存绝对路径）",
            legacyUri,
            local.transactions.single().attachmentUri,
        )
    }

    @Test
    fun `非法的相对路径在导入侧记为 null`() {
        val payload = BackupPayload(
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = "files/attachments/../../databases/app.db",
                ),
            ),
        )

        val local = BackupFilePayloadMapper.toLocal(payload, attachmentsDir(), avatarsDir())

        assertNull(
            "路径穿越的引用不能被换算成本机路径",
            local.transactions.single().attachmentUri,
        )
    }

    @Test
    fun `null 路径保持 null`() {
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

        val relative = BackupFilePayloadMapper.toRelative(payload)
        val local = BackupFilePayloadMapper.toLocal(payload, attachmentsDir(), avatarsDir())

        assertNull(relative.transactions.single().attachmentUri)
        assertNull(local.transactions.single().attachmentUri)
    }

    @Test
    fun `换算往返一次 内容不变`() {
        val original = BackupPayload(
            userProfiles = listOf(
                UserProfileEntity(id = 1L, name = "伙伴", avatarUri = uriOf(avatarsDir(), "b.jpg")),
            ),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    amount = 1200L,
                    type = 0,
                    categoryId = 1L,
                    date = 1_700_000_000_000L,
                    attachmentUri = uriOf(attachmentsDir(), "a.jpg"),
                ),
            ),
        )

        val roundTrip = BackupFilePayloadMapper.toLocal(
            BackupFilePayloadMapper.toRelative(original),
            attachmentsDir(),
            avatarsDir(),
        )

        assertEquals(original, roundTrip)
    }

    @Test
    fun `任务多附件与记账附件使用同一套备份路径换算`() {
        val original = BackupPayload(
            tasks = listOf(
                TaskEntity(
                    id = 1L,
                    title = "带附件的任务",
                    attachmentsJson = StoredAttachmentCodec.encode(
                        listOf(
                            StoredAttachment(uriOf(attachmentsDir(), "a.pdf"), "a.pdf"),
                            StoredAttachment(uriOf(attachmentsDir(), "b.png"), "b.png"),
                        ),
                    ),
                ),
            ),
        )

        val relative = BackupFilePayloadMapper.toRelative(original)
        val local = BackupFilePayloadMapper.toLocal(relative, attachmentsDir(), avatarsDir())

        assertEquals(
            listOf("files/attachments/a.pdf", "files/attachments/b.png"),
            StoredAttachmentCodec.decode(relative.tasks.single().attachmentsJson).map { it.uri },
        )
        assertEquals(original, local)
    }
}
