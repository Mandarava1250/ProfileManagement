package com.example.personalassistant.core.backup.files

import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.storage.StoredAttachmentCodec
import java.io.File

/**
 * Phase 30 P7.2：payload 层面「绝对路径 ↔ 相对路径」的换算。
 *
 * 只有两张表带文件路径：
 * - `transactions.attachmentUri` —— 记账附件
 * - `user_profiles.avatarUri` —— 账户头像
 *
 * ## 库里永远存绝对路径，备份里分版本存
 * 这是 P7.2 定下的**口径**：
 *
 * | 位置 | 存什么 |
 * |------|--------|
 * | 数据库（运行时） | 本机绝对路径 `file:///data/.../files/attachments/x.jpg` |
 * | 备份（formatVersion = 6） | 相对路径 `files/attachments/x.jpg` |
 * | 备份（formatVersion ≤ 5，老备份） | 本机绝对路径（原样保留） |
 *
 * 换句话说：**数据库那一侧的口径不变**（永远绝对路径），
 * 只有备份文件里的写法变了 —— 这样 UI / DAO / 业务代码一个字都不用改。
 *
 * ## 新老分流怎么判
 * 靠 [BackupFilePaths.looksAbsolute]：
 * - 看着像绝对路径（`file://…` / `/…` / `content://…`）→ 老备份口径，**原样保留**；
 * - 相对路径 → 新备份口径，换算成本机绝对路径；
 * - 相对路径但**格式非法**（路径穿越等）→ 记为 null（这个附件不可用）。
 *
 * ## 为什么老备份的绝对路径「原样保留」而不是换算
 * 老备份**本来就没带文件**（P7.2 之前附件 / 头像不进备份），
 * 里面的绝对路径指向的是**备份来源那台设备**的目录。
 * 换算成新设备的路径只会得到一个同样不存在的文件 —— 那是**假修复**。
 * 原样保留至少语义诚实：这条流水确实带着一个本机没有的附件。
 */
object BackupFilePayloadMapper {

    /**
     * 导出侧：把 payload 里的绝对路径换成备份用的相对路径。
     *
     * 换不掉的（比如 null、或不是本 app 管理的目录）**原样保留** ——
     * 导入侧会按「绝对路径」分流，不会把它误当成相对路径去拼目录。
     */
    fun toRelative(payload: BackupPayload): BackupPayload = payload.copy(
        userProfiles = payload.userProfiles.map { profile ->
            profile.copy(avatarUri = toRelativeUri(profile.avatarUri))
        },
        transactions = payload.transactions.map { tx ->
            tx.copy(attachmentUri = toRelativeUri(tx.attachmentUri))
        },
        tasks = payload.tasks.map { task ->
            task.copy(
                attachmentsJson = StoredAttachmentCodec.rewriteUris(task.attachmentsJson) {
                    toRelativeUri(it)
                },
            )
        },
    )

    /**
     * 导入侧：把 payload 里的相对路径换成本机绝对路径。
     *
     * @param attachmentsDir 本机附件目录（`filesDir/attachments`）
     * @param avatarsDir 本机头像目录（`filesDir/avatars`）
     */
    fun toLocal(
        payload: BackupPayload,
        attachmentsDir: File,
        avatarsDir: File,
    ): BackupPayload = payload.copy(
        userProfiles = payload.userProfiles.map { profile ->
            profile.copy(avatarUri = toLocalUri(profile.avatarUri, attachmentsDir, avatarsDir))
        },
        transactions = payload.transactions.map { tx ->
            tx.copy(attachmentUri = toLocalUri(tx.attachmentUri, attachmentsDir, avatarsDir))
        },
        tasks = payload.tasks.map { task ->
            task.copy(
                attachmentsJson = StoredAttachmentCodec.rewriteUris(task.attachmentsJson) {
                    toLocalUri(it, attachmentsDir, avatarsDir)
                },
            )
        },
    )

    /** 绝对路径 → 相对路径；换不掉就原样返回 */
    private fun toRelativeUri(uri: String?): String? {
        if (uri == null) return null
        return BackupFilePaths.toRelativePath(uri) ?: uri
    }

    /**
     * 相对路径 → 本机绝对路径；老备份的绝对路径原样保留；非法相对路径记 null。
     *
     * 目标目录由**路径自己声明的类别**决定（`files/attachments/…` → 附件目录），
     * 而不是由调用方决定 —— 免得一份畸形备份把头像写进附件目录（或反过来）。
     */
    private fun toLocalUri(uri: String?, attachmentsDir: File, avatarsDir: File): String? {
        if (uri == null) return null
        // 老备份口径：绝对路径原样保留
        if (BackupFilePaths.looksAbsolute(uri)) return uri
        val parsed = BackupFilePaths.parseRelativePath(uri) ?: return null
        val dir = when (parsed.kind) {
            BackupFilePaths.FileKind.ATTACHMENTS -> attachmentsDir
            BackupFilePaths.FileKind.AVATARS -> avatarsDir
        }
        return BackupFilePaths.absoluteUriFor(dir, parsed.kind, parsed.fileName)
    }
}
