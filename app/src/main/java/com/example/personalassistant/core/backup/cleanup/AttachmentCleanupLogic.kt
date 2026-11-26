package com.example.personalassistant.core.backup.cleanup

import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 8 Sub-step 5（plan 8c.2）：附件 / 头像孤儿文件清理逻辑
 *
 * ## 背景
 * Phase 2（[com.example.personalassistant.core.storage.AttachmentStore]）把用户选的图片
 * 压缩到 1080p JPEG 写入 `filesDir/attachments/`。删除流水时**没有联动删附件文件**，
 * 长期积累孤儿文件占据 app 私有空间。
 *
 * ## Phase 30 P7.2：两类「缺失」必须分开
 * 附件文件与数据库记录是**两份**状态。它们对不上有两种**方向相反**的情况，
 * 处理方式也完全相反 —— 混为一谈会出事：
 *
 * | 类别 | 现象 | 处置 |
 * |------|------|------|
 * | **孤儿文件** | 磁盘上有文件，数据库里没有引用 | **删掉**（没人要它） |
 * | **缺失文件** | 数据库里有引用，磁盘上没文件 | **不能删**（本来就没文件可删），只能报告 |
 *
 * - [findOrphans] —— 孤儿文件（磁盘有、库里没引用）→ 可删。
 *   Phase 30 P7.2 之后，这一路的来源多了一种：**导入备份**。
 *   备份里可能带了源设备上已经没人引用的附件文件；导入时它们被写进了本机存储目录，
 *   但数据库里没有对应记录 —— 磁盘有、库里没有，正是这里要清理的。
 *   （24h 周期跑的 [AttachmentCleanupWorker] 会把它们收掉。）
 * - [findMissingFiles] —— 缺失文件（库里有引用、磁盘没文件）→ 悬空引用，**只报告不删**。
 *   这一路以前**完全没有检测**。它有三种来源：
 *   ① 用户在系统里清过 app 数据；② 导入的老备份（formatVersion ≤ 5）里的附件路径
 *   指向的是**来源设备**的目录，本机自然没有那个文件；③ 落盘失败。
 *   这三种都不该靠「删」来「修」—— 库里那行数据是用户的，删了才是真丢数据。
 *
 * ## Phase 2.8：头像目录也参与清理
 *
 * 头像住在 `filesDir/avatars/`，引用写在 `user_profiles.avatarUri`。
 * 以前这里只扫附件目录、只查 `transactions.attachmentUri` —— 头像目录里
 * 那些**已经没人引用**的头像文件会一直躺在盘上吃空间。
 *
 * 一旦把头像目录纳入扫描，**引用集合就必须同时包含 `user_profiles.avatarUri`**：
 * 少了这一项，头像文件会被当成「没人要」删掉，而 `user_profiles` 里那一行
 * 还指着它 → 用户资料里的头像 404。
 *
 * ## 策略
 * 每个目录配**自己那份**引用集合，与该目录下的文件名做双向差集：
 * - 文件名（URI 末段）**不在** referenced 集合里 → 孤儿文件（[findOrphans]）
 * - 文件名**在** referenced 集合里、但磁盘上找不到 → 缺失文件（[findMissingFiles]）
 *
 * ⚠️ 附件与头像是两个目录、两份引用集合，**不能混**：
 * 把头像的引用混进附件的集合，会让 [findMissingFiles] 把每个头像都报成「附件缺失」。
 *
 * ## 测试友好
 * 三个依赖（dir / referenced / deleter）都通过构造参数注入，**纯 JVM 单测即可**：
 * - `attachmentDir`：`File`（JUnit @Rule TemporaryFolder）
 * - `referencedUrisProvider`：`suspend () -> List<String>`（lambda 写死返回值）
 * - `fileDeleter`：`suspend (String) -> Unit`（lambda 记录调用）
 *
 * 不引入 [kotlinx.coroutines.Dispatchers.IO] 等运行期 dispatcher，方便测。
 *
 * ## 与 Worker 的关系
 * 本类是纯逻辑，被 [AttachmentCleanupWorker] 包装后跑在 WorkManager 上。
 * 测试只需覆盖本类，Worker 集成测试留给 Phase 9+（需要 HiltWorkerFactory 全套）。
 */
@Singleton
class AttachmentCleanupLogic @Inject constructor(
    private val attachmentDir: File,
    private val referencedUrisProvider: suspend () -> List<String>,
    private val fileDeleter: suspend (String) -> Unit,
    /**
     * Phase 2.8：头像目录。`null` = 不参与清理（保持只扫附件目录的旧行为）。
     */
    private val avatarsDir: File? = null,
    /**
     * Phase 2.8：头像引用集合（`user_profiles.avatarUri`）。
     */
    private val referencedAvatarUrisProvider: suspend () -> List<String> = { emptyList() },
    /**
     * Phase 2.8：头像文件删除器。
     */
    private val avatarFileDeleter: suspend (String) -> Unit = { },
) {

    /**
     * 一个待清理的目录：磁盘目录 + **这个目录自己那份**引用集合 + 删除器。
     *
     * 为什么按目录分组：附件与头像是两个目录、两份引用集合。
     * 混在一起就会互相误判（见类注释）。
     */
    private class Scope(
        val dir: File,
        val referencedNames: Set<String>,
        val deleter: suspend (String) -> Unit,
    )

    /**
     * 当前参与清理的所有目录。
     *
     * 头像目录为 `null` 时只返回附件那一个 scope —— 行为与 Phase 2.8 之前完全一致。
     */
    private suspend fun scopes(): List<Scope> {
        val scopes = mutableListOf(
            Scope(
                dir = attachmentDir,
                referencedNames = referencedFileNames(referencedUrisProvider()),
                deleter = fileDeleter,
            ),
        )
        val avatars = avatarsDir ?: return scopes
        scopes += Scope(
            dir = avatars,
            referencedNames = referencedFileNames(referencedAvatarUrisProvider()),
            deleter = avatarFileDeleter,
        )
        return scopes
    }

    /**
     * **孤儿文件**：磁盘上有、数据库里没有引用 → 可以删。
     *
     * 不删除（返回空列表）。
     *
     * @return 孤儿文件名（不含路径）列表
     */
    suspend fun findOrphans(): List<String> {
        val orphans = mutableListOf<String>()
        for (scope in scopes()) {
            if (!scope.dir.exists()) continue
            // 列磁盘目录下的所有文件
            val onDisk = scope.dir.listFiles().orEmpty()
                .filter { it.isFile }
            // 差集：磁盘上有、库里没引用
            onDisk.filter { it.name !in scope.referencedNames }.forEach { orphans += it.name }
        }
        return orphans.distinct()
    }

    /**
     * **缺失文件**：数据库里有引用、磁盘上却没有文件 → 悬空引用。
     *
     * ⚠️ 这一类**不能删** —— 磁盘上本来就没有文件，「删」什么也删不掉，
     * 而库里那行数据是用户的（金额 / 备注 / 分类都在），删库才是真丢数据。
     * 所以这里只**报告**，由上层决定要不要提示用户。
     *
     * @return 缺失的文件名（不含路径）列表
     */
    suspend fun findMissingFiles(): List<String> {
        val missing = mutableListOf<String>()
        for (scope in scopes()) {
            if (!scope.dir.exists()) {
                // 目录都不存在 → 引用指向的文件自然也不存在 → 全是缺失
                missing += scope.referencedNames
            } else {
                scope.referencedNames
                    .filter { name -> !File(scope.dir, name).isFile }
                    .forEach { missing += it }
            }
        }
        return missing.distinct().sorted()
    }

    /**
     * 列出孤儿 + 删除，返回处理掉的孤儿数量。
     *
     * 只删孤儿文件；缺失文件（悬空引用）不动 —— 见 [findMissingFiles]。
     */
    suspend fun cleanup(): Int {
        var processed = 0
        for (scope in scopes()) {
            if (!scope.dir.exists()) continue
            val onDisk = scope.dir.listFiles().orEmpty()
                .filter { it.isFile }
            onDisk.filter { it.name !in scope.referencedNames }.forEach { file ->
                scope.deleter(file.name)
                processed++
            }
        }
        return processed
    }

    /** 全库引用到的文件名集合（URI 末段） */
    private fun referencedFileNames(uris: List<String>): Set<String> =
        uris.mapNotNull { uriString -> extractFileName(uriString) }
            .toSet()

    /**
     * 从 `file:///.../attachments/abc.jpg` 提取 `abc.jpg`。
     * 防御性写法：取最后一段路径分隔符之后的部分。
     *
     * 相对路径（`files/attachments/abc.jpg`，Phase 30 P7.2 的备份格式）同样适用 ——
     * 末段一样是文件名。
     */
    private fun extractFileName(uriString: String): String? {
        val trimmed = uriString.substringAfterLast('/')
        return trimmed.takeIf { it.isNotEmpty() }
    }
}

/**
 * 附件 / 头像文件与数据库记录的**两类不一致**。
 *
 * @param orphanFiles 磁盘上有、库里没引用 → 可删
 * @param missingFiles 库里引用了、磁盘没文件 → 悬空引用，不可删
 */
data class AttachmentCleanupReport(
    val orphanFiles: List<String>,
    val missingFiles: List<String>,
) {
    /** 有没有需要处理的孤儿文件 */
    val hasOrphans: Boolean get() = orphanFiles.isNotEmpty()

    /** 有没有悬空引用 */
    val hasMissing: Boolean get() = missingFiles.isNotEmpty()
}
