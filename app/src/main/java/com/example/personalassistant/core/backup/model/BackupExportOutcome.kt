package com.example.personalassistant.core.backup.model

/**
 * 导出结果的「不完整部分」清单。
 *
 * ## 为什么需要它
 * 单个附件 / 头像超过 [BackupLimits.MAX_ATTACHMENT_BYTES] 时，
 * 导出器会**跳过这个文件**、其余数据照常导出 ——
 * 一张 20 MB 的图不该让用户「三年的流水也导不出来」。
 *
 * 但「导出成功」这句话如果只字不提这件事，用户换机恢复后才发现那些附件没了 ——
 * 他会以为备份是完整的。**成功但不完整，必须说出来。**
 *
 * 对比：**区段总量**超限是抛 [BackupTooLargeException] 整体失败（口径正确），
 * 只有「单个文件超限」才是跳过 —— 现在这两件事都能被用户看见。
 *
 * @param skippedAttachments 被跳过的附件 / 头像的**相对路径**（ZIP 内路径）。
 */
data class BackupExportOutcome(
    val skippedAttachments: List<String> = emptyList(),
) {
    /** 这次导出有没有「少东西」 */
    val hasSkippedAttachments: Boolean get() = skippedAttachments.isNotEmpty()
}
