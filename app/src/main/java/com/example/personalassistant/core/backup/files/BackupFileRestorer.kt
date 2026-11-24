package com.example.personalassistant.core.backup.files

import com.example.personalassistant.core.backup.model.BackupPayload
import java.io.File

/**
 * Phase 30 P7.2：导入备份时，把文件**落回本机存储目录**并把路径**还原成本机绝对路径**。
 *
 * ## 两条读路径都要走这里
 * - 整表替换：[com.example.personalassistant.core.backup.importer.BackupImporter.import]
 * - 预览后导入：[com.example.personalassistant.feature.settings.backup.BackupPreviewViewModel]
 *
 * 两边都在**写库之前**完成「落文件 + 换路径」，保证**进库的永远是本机绝对路径**。
 *
 * ## ⚠️ 为什么要先落文件再写库
 * 反过来（先写库再落文件）的话，文件落盘失败 → 库里已经有一行指向不存在文件的记录。
 * 现在这个顺序下，落盘失败只会导致「备份里的文件没恢复」，
 * 库里那条记录的附件引用会指向一个不存在的文件 —— 状态一致、可诊断。
 *
 * 至于「文件落盘了、但库事务回滚了」→ 那些文件就成了**孤儿文件**
 * （磁盘上有、库里没有引用），由
 * [com.example.personalassistant.core.backup.cleanup.AttachmentCleanupLogic] 清理。
 *
 * ## 为什么不用 Context
 * 目录由构造参数传入（[attachmentsDir] / [avatarsDir]），
 * 生产侧由 Hilt 用 `context.filesDir` 装出来，测试侧直接给临时目录 ——
 * 这样这一层能在**纯 JVM** 里测（项目没引 Robolectric，`Context` 在单测里是 stub）。
 */
class BackupFileRestorer(
    private val attachmentsDir: File,
    private val avatarsDir: File,
) {

    /**
     * 把备份里的文件条目写进本机存储目录。
     *
     * @param fileBytes 相对路径 → 文件字节（来自 ZIP 的 `files/` 区段里的条目）
     * @return 实际写成功的文件数
     */
    fun restoreFiles(fileBytes: Map<String, ByteArray>): Int {
        var written = 0
        fileBytes.forEach { (relativePath, bytes) ->
            val parsed = BackupFilePaths.parseRelativePath(relativePath) ?: return@forEach
            val dir = dirFor(parsed.kind)
            if (BackupFileStore.writeBytes(dir, parsed.fileName, bytes)) {
                written++
            }
        }
        return written
    }

    /**
     * 把 payload 里的相对路径换成本机绝对路径。
     *
     * 老备份（绝对路径）原样保留 —— 详见
     * [BackupFilePayloadMapper] 里「为什么老备份的绝对路径原样保留」那一节。
     */
    fun restorePaths(payload: BackupPayload): BackupPayload =
        BackupFilePayloadMapper.toLocal(payload, attachmentsDir, avatarsDir)

    /** 落盘 + 换路径，一步到位 */
    fun restore(fileBytes: Map<String, ByteArray>, payload: BackupPayload): BackupPayload {
        restoreFiles(fileBytes)
        return restorePaths(payload)
    }

    private fun dirFor(kind: BackupFilePaths.FileKind): File = when (kind) {
        BackupFilePaths.FileKind.ATTACHMENTS -> attachmentsDir
        BackupFilePaths.FileKind.AVATARS -> avatarsDir
    }
}
