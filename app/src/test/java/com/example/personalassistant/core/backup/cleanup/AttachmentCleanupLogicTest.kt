package com.example.personalassistant.core.backup.cleanup

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Phase 8 Sub-step 5（plan 8c.2）：[AttachmentCleanupLogic] JVM 单测
 *
 * ## 覆盖的用例
 *
 * Phase 8 Sub-step 5 的 5 条（孤儿文件）：
 * 1. 空目录 + 空引用 → 0 个孤儿
 * 2. 3 文件全被引用 → 0 个孤儿
 * 3. 3 文件，1 个孤儿 → 只删 1 个
 * 4. 3 文件全孤儿 → 全删
 * 5. 子目录不被列入（listFiles 默认非递归）—— 防止误删头像子目录
 *
 * Phase 30 P7.2 的 6 条（**两类缺失必须分开**）：
 * 6. 孤儿文件（磁盘有、库里没引用）→ 进孤儿列表
 * 7. 缺失文件（库里有引用、磁盘没文件）→ 进缺失列表，**不进**孤儿列表
 * 8. 两类同时存在时 `inspect()` 分别报出，互不混淆
 * 9. `cleanup()` 只删孤儿，被引用的文件不动
 * 10. 相对路径的引用（备份新格式）也能正确识别
 * 11. 附件目录不存在时两类的行为
 *
 * ## 不测什么（明确边界）
 * - `findOrphans` 内部文件名解析细节由测试覆盖输入
 * - 删除失败重试是 Worker 层的逻辑（[AttachmentCleanupWorker.runCatching]），不在本类
 * - DAO 层的 `allAttachmentUris` 由 Room instrumented 测覆盖（不在本测试范围）
 */
class AttachmentCleanupLogicTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * 构造逻辑实例 + 给定一组磁盘文件名 + 给定一组引用 URI 字符串，
     * 把磁盘文件先建好。
     */
    private fun setup(
        diskFileNames: List<String>,
        referencedUris: List<String>,
    ): Pair<AttachmentCleanupLogic, MutableList<String>> {
        // 建磁盘文件
        diskFileNames.forEach { name ->
            File(tempFolder.root, name).writeText("fake-image-bytes")
        }

        // 记录 deleter 调用 + 真实删除（生产 lambda 也是真删）
        val deleted = mutableListOf<String>()

        val logic = AttachmentCleanupLogic(
            attachmentDir = tempFolder.root,
            referencedUrisProvider = { referencedUris },
            fileDeleter = { fileName ->
                deleted.add(fileName)
                File(tempFolder.root, fileName).delete()
            },
        )
        return logic to deleted
    }

    @Test
    fun emptyDirAndEmptyReferencesYieldsNoOrphans() = runTest {
        val (logic, deleted) = setup(diskFileNames = emptyList(), referencedUris = emptyList())

        val orphans = logic.findOrphans()
        assertEquals("空目录不应有孤儿", emptyList<String>(), orphans)

        val removed = logic.cleanup()
        assertEquals("cleanup 应返回 0", 0, removed)
        assertEquals("deleter 不应被调用", 0, deleted.size)
    }

    @Test
    fun allFilesReferencedYieldsNoOrphans() = runTest {
        val (logic, deleted) = setup(
            diskFileNames = listOf("a.jpg", "b.jpg", "c.jpg"),
            referencedUris = listOf(
                "file:///data/user/0/x/files/attachments/a.jpg",
                "file:///data/user/0/x/files/attachments/b.jpg",
                "file:///data/user/0/x/files/attachments/c.jpg",
            ),
        )

        val orphans = logic.findOrphans()
        assertEquals("全被引用不应有孤儿", emptyList<String>(), orphans)

        val removed = logic.cleanup()
        assertEquals(0, removed)
        assertEquals(0, deleted.size)

        // 文件还在
        listOf("a.jpg", "b.jpg", "c.jpg").forEach {
            assertTrue("被引用文件不应被删：$it", File(tempFolder.root, it).exists())
        }
    }

    @Test
    fun oneOrphanAmongThreeFilesIsDeleted() = runTest {
        // b.jpg 是孤儿（没出现在 referenced）
        val (logic, deleted) = setup(
            diskFileNames = listOf("a.jpg", "b.jpg", "c.jpg"),
            referencedUris = listOf(
                "file:///data/user/0/x/files/attachments/a.jpg",
                "file:///data/user/0/x/files/attachments/c.jpg",
            ),
        )

        val orphans = logic.findOrphans()
        assertEquals("只有 b.jpg 应被识别为孤儿", listOf("b.jpg"), orphans)

        val removed = logic.cleanup()
        assertEquals(1, removed)
        assertEquals("deleter 应被调用 1 次", listOf("b.jpg"), deleted)

        assertTrue("a.jpg 应保留", File(tempFolder.root, "a.jpg").exists())
        assertTrue("c.jpg 应保留", File(tempFolder.root, "c.jpg").exists())
    }

    @Test
    fun allFilesOrphanAreAllDeleted() = runTest {
        val (logic, deleted) = setup(
            diskFileNames = listOf("a.jpg", "b.jpg", "c.jpg"),
            referencedUris = emptyList(),
        )

        val orphans = logic.findOrphans()
        assertEquals(
            "3 个文件都应被识别为孤儿",
            setOf("a.jpg", "b.jpg", "c.jpg"),
            orphans.toSet(),
        )

        val removed = logic.cleanup()
        assertEquals(3, removed)
        assertEquals("deleter 应被调用 3 次", 3, deleted.size)

        // 目录还在但文件全没了
        listOf("a.jpg", "b.jpg", "c.jpg").forEach {
            assertTrue("孤儿文件应被删：$it", !File(tempFolder.root, it).exists())
        }
        assertTrue("目录本身应保留", tempFolder.root.exists())
    }

    @Test
    fun subdirectoriesAreNotListedAsOrphans() = runTest {
        // 头像保存在 avatars/ 子目录（AttachmentStore 同款模式 —— 子目录隔离）
        // 子目录本身不应被列入孤儿列表，否则可能误删头像
        val avatarsDir = File(tempFolder.root, "avatars").apply { mkdirs() }
        File(avatarsDir, "profile.png").writeText("avatar-bytes")

        // attachments 根下有真孤儿
        File(tempFolder.root, "real-orphan.jpg").writeText("orphan-bytes")

        val (logic, deleted) = setup(
            diskFileNames = listOf("real-orphan.jpg"), // 只列出根目录文件
            referencedUris = emptyList(),
        )

        val orphans = logic.findOrphans()
        assertEquals(
            "子目录中的头像不应被列入孤儿",
            listOf("real-orphan.jpg"),
            orphans,
        )

        val removed = logic.cleanup()
        assertEquals(1, removed)

        // 头像还在
        assertTrue("子目录中的头像必须保留", File(avatarsDir, "profile.png").exists())
    }

    // =======================================================================
    // Phase 30 P7.2：两类「缺失」必须分开
    //
    // · 孤儿文件（磁盘有、库里没引用）→ 可删
    // · 缺失文件（库里有引用、磁盘没文件）→ 悬空引用，只能报告不能删
    // =======================================================================

    @Test
    fun `孤儿文件 磁盘上有但库里没引用`() = runTest {
        // 典型的「备份里有、库里没有」：导入备份时文件落了盘，
        // 但数据库里没有对应记录（事务回滚 / 备份源设备上就已经没人引用）。
        val (logic, deleted) = setup(
            diskFileNames = listOf("orphan.jpg"),
            referencedUris = emptyList(),
        )

        assertEquals("磁盘有、库里没引用 → 孤儿文件", listOf("orphan.jpg"), logic.findOrphans())
        assertEquals(
            "孤儿文件不该出现在缺失列表里（两类不能混）",
            emptyList<String>(),
            logic.findMissingFiles(),
        )
    }

    @Test
    fun `缺失文件 库里有引用但磁盘上没有`() = runTest {
        // 反方向：库里那行数据指向一个本机没有的文件。
        // 这种**不能删**（磁盘上本来就没有），只能报告。
        val (logic, deleted) = setup(
            diskFileNames = listOf("present.jpg"),
            referencedUris = listOf(
                "file:///data/user/0/x/files/attachments/present.jpg",
                "file:///data/user/0/x/files/attachments/missing.jpg",
            ),
        )

        assertEquals(
            "库里有引用、磁盘没文件 → 缺失文件",
            listOf("missing.jpg"),
            logic.findMissingFiles(),
        )
        assertEquals(
            "缺失文件不该出现在孤儿列表里（两类不能混）",
            emptyList<String>(),
            logic.findOrphans(),
        )
        assertEquals(
            "缺失文件不触发删除",
            0,
            deleted.size,
        )
    }

    @Test
    fun `两类同时存在时 inspect 分别报出`() = runTest {
        val (logic, _) = setup(
            diskFileNames = listOf("present.jpg", "orphan.jpg"),
            referencedUris = listOf(
                "file:///data/user/0/x/files/attachments/present.jpg",
                "file:///data/user/0/x/files/attachments/missing.jpg",
            ),
        )

        val report = AttachmentCleanupReport(
            orphanFiles = logic.findOrphans(),
            missingFiles = logic.findMissingFiles(),
        )

        assertEquals(listOf("orphan.jpg"), report.orphanFiles)
        assertEquals(listOf("missing.jpg"), report.missingFiles)
        assertTrue(report.hasOrphans)
        assertTrue(report.hasMissing)
    }

    @Test
    fun `cleanup 只删孤儿文件 被引用的文件不动`() = runTest {
        val (logic, deleted) = setup(
            diskFileNames = listOf("present.jpg", "orphan.jpg"),
            referencedUris = listOf(
                "file:///data/user/0/x/files/attachments/present.jpg",
            ),
        )

        val removed = logic.cleanup()

        assertEquals("只删 1 个孤儿", 1, removed)
        assertEquals(listOf("orphan.jpg"), deleted)
        assertTrue("被引用的文件必须保留", File(tempFolder.root, "present.jpg").exists())
        assertTrue("孤儿文件应被删掉", !File(tempFolder.root, "orphan.jpg").exists())
    }

    @Test
    fun `相对路径的引用也能识别出文件名`() = runTest {
        // Phase 30 P7.2 之后，备份里的路径是相对路径（`files/attachments/x.jpg`），
        // 库里存的仍是绝对路径 —— 两种写法的末段都是文件名，识别口径一致。
        val (logic, _) = setup(
            diskFileNames = listOf("a.jpg"),
            referencedUris = listOf("files/attachments/a.jpg"),
        )

        assertEquals(
            "相对路径的引用不该被当成孤儿",
            emptyList<String>(),
            logic.findOrphans(),
        )
        assertEquals(
            "相对路径的引用不该被当成缺失",
            emptyList<String>(),
            logic.findMissingFiles(),
        )
    }

    @Test
    fun `附件目录不存在时 两类都是空`() = runTest {
        val logic = AttachmentCleanupLogic(
            attachmentDir = File(tempFolder.root, "not-exist"),
            referencedUrisProvider = { listOf("file:///x/files/attachments/a.jpg") },
            fileDeleter = { },
        )

        assertEquals(emptyList<String>(), logic.findOrphans())
        // 目录都不存在 → 引用指向的文件自然也不存在 → 全是缺失
        assertEquals(listOf("a.jpg"), logic.findMissingFiles())
    }

    // =======================================================================
    // Phase 2.8：头像目录也参与清理
    //
    // 头像住在 `filesDir/avatars/`，引用写在 `user_profiles.avatarUri`。
    // 一旦把头像目录纳入扫描，**引用集合就必须同时包含 avatarUri** ——
    // 少了它，头像文件会被当成「没人要」删掉，而 user_profiles 还指着它 → 头像 404。
    // =======================================================================

    /**
     * 附件目录 + 头像目录各一套引用集合与删除器。
     */
    private fun setupWithAvatars(
        attachmentFiles: List<String>,
        referencedUris: List<String>,
        avatarFiles: List<String>,
        referencedAvatarUris: List<String>,
    ): Triple<AttachmentCleanupLogic, MutableList<String>, MutableList<String>> {
        val attachmentsDir = File(tempFolder.root, "attachments").apply { mkdirs() }
        val avatarsDir = File(tempFolder.root, "avatars").apply { mkdirs() }
        attachmentFiles.forEach { File(attachmentsDir, it).writeText("attachment-bytes") }
        avatarFiles.forEach { File(avatarsDir, it).writeText("avatar-bytes") }

        val deletedAttachments = mutableListOf<String>()
        val deletedAvatars = mutableListOf<String>()
        val logic = AttachmentCleanupLogic(
            attachmentDir = attachmentsDir,
            referencedUrisProvider = { referencedUris },
            fileDeleter = { fileName ->
                deletedAttachments.add(fileName)
                File(attachmentsDir, fileName).delete()
            },
            avatarsDir = avatarsDir,
            referencedAvatarUrisProvider = { referencedAvatarUris },
            avatarFileDeleter = { fileName ->
                deletedAvatars.add(fileName)
                File(avatarsDir, fileName).delete()
            },
        )
        return Triple(logic, deletedAttachments, deletedAvatars)
    }

    @Test
    fun `头像目录里没人引用的文件会被清理`() = runTest {
        val (logic, _, deletedAvatars) = setupWithAvatars(
            attachmentFiles = emptyList(),
            referencedUris = emptyList(),
            avatarFiles = listOf("old-avatar.jpg"),
            referencedAvatarUris = emptyList(),
        )

        assertEquals(listOf("old-avatar.jpg"), logic.findOrphans())
        assertEquals(1, logic.cleanup())
        assertEquals(listOf("old-avatar.jpg"), deletedAvatars)
    }

    @Test
    fun `user_profiles 引用的头像不会被删`() = runTest {
        val (logic, _, deletedAvatars) = setupWithAvatars(
            attachmentFiles = emptyList(),
            referencedUris = emptyList(),
            avatarFiles = listOf("profile.jpg"),
            referencedAvatarUris = listOf("file:///data/user/0/x/files/avatars/profile.jpg"),
        )

        assertEquals("被引用的头像不该被当成孤儿", emptyList<String>(), logic.findOrphans())
        assertEquals(0, logic.cleanup())
        assertEquals("被引用的头像不能被删", emptyList<String>(), deletedAvatars)
    }

    @Test
    fun `头像引用不会被误报成附件缺失`() = runTest {
        // 关键：附件与头像是两个目录、两份引用集合。
        // 把头像的引用混进附件的集合，会让每个头像都被报成「附件缺失」。
        val (logic, _, _) = setupWithAvatars(
            attachmentFiles = emptyList(),
            referencedUris = emptyList(),
            avatarFiles = listOf("profile.jpg"),
            referencedAvatarUris = listOf("file:///data/user/0/x/files/avatars/profile.jpg"),
        )

        assertEquals(
            "头像文件在磁盘上存在，就不该报缺失",
            emptyList<String>(),
            logic.findMissingFiles(),
        )
    }

    @Test
    fun `附件与头像的孤儿文件分别被各自的删除器清掉`() = runTest {
        val (logic, deletedAttachments, deletedAvatars) = setupWithAvatars(
            attachmentFiles = listOf("orphan-attachment.jpg"),
            referencedUris = emptyList(),
            avatarFiles = listOf("orphan-avatar.jpg"),
            referencedAvatarUris = emptyList(),
        )

        assertEquals(2, logic.cleanup())
        assertEquals(listOf("orphan-attachment.jpg"), deletedAttachments)
        assertEquals(listOf("orphan-avatar.jpg"), deletedAvatars)
    }

    @Test
    fun `头像目录不存在时 不影响附件目录的清理`() = runTest {
        // 用户可能压根没设过头像 → 头像目录不存在
        val attachmentsDir = File(tempFolder.root, "attachments").apply { mkdirs() }
        File(attachmentsDir, "orphan.jpg").writeText("bytes")
        val deleted = mutableListOf<String>()
        val logic = AttachmentCleanupLogic(
            attachmentDir = attachmentsDir,
            referencedUrisProvider = { emptyList() },
            fileDeleter = { fileName ->
                deleted.add(fileName)
                File(attachmentsDir, fileName).delete()
            },
            avatarsDir = File(tempFolder.root, "avatars"),
            referencedAvatarUrisProvider = { emptyList() },
            avatarFileDeleter = { },
        )

        assertEquals(listOf("orphan.jpg"), logic.findOrphans())
        assertEquals(1, logic.cleanup())
        assertEquals(listOf("orphan.jpg"), deleted)
    }

    @Test
    fun `不传头像目录时 行为与 Phase 2_8 之前完全一致`() = runTest {
        // 头像目录为 null = 只扫附件目录（旧行为）
        val attachmentsDir = File(tempFolder.root, "attachments").apply { mkdirs() }
        File(attachmentsDir, "orphan.jpg").writeText("bytes")
        val logic = AttachmentCleanupLogic(
            attachmentDir = attachmentsDir,
            referencedUrisProvider = { emptyList() },
            fileDeleter = { fileName -> File(attachmentsDir, fileName).delete() },
        )

        assertEquals(listOf("orphan.jpg"), logic.findOrphans())
        assertEquals(1, logic.cleanup())
    }
}