package com.example.personalassistant.feature.settings

/**
 * Phase 31：备份文件的 MIME 白名单 —— **单一真源**。
 *
 * ## 为什么需要它
 *
 * 导出端写出的备份文件有两种形态（见
 * [com.example.personalassistant.core.backup.scheduler.DailyAutoBackupWorker]）：
 *
 * - 明文：`.zip` + `application/zip`
 * - 密文：`.cyrbak` + `application/octet-stream`
 *
 * 而恢复入口以前只放行 `application/zip`：
 *
 * ```kotlin
 * launcher.launch(arrayOf("application/zip"))
 * ```
 *
 * DocumentsUI 按 MIME 过滤 → **加密备份在文件选择器里根本看不见** →
 * 用户明明导出了密文备份，恢复时却找不到它 → P7.1 的加密功能等于 0 可用。
 *
 * ## 为什么把常量放这里
 *
 * 两个恢复入口（[BackupPreviewScreen] 的预览恢复 + [SettingsScreen] 的快速恢复）
 * 必须放行**同一组** MIME —— 少一处就又出现「快速恢复能用、预览恢复不能用」
 * 这种口径分叉。所以抽成本文件，两个入口共用 [ACCEPTED]。
 *
 * ## 为什么还留 `application/x-zip-compressed`
 *
 * 部分国产 ROM 的文件管理器把 zip 报成这个类型。
 */
object BackupMimeTypes {

    /**
     * 恢复入口放行的 MIME 集合。
     *
     * 直接传给 `ActivityResultContracts.OpenDocument` 的 `launch()`。
     */
    val ACCEPTED: Array<String> = arrayOf(
        "application/zip",
        "application/x-zip-compressed",
        // 加密备份（.cyrbak）
        "application/octet-stream",
    )
}
