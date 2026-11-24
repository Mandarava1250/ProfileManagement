package com.example.personalassistant.core.backup.files

import java.io.File

/**
 * Phase 30 P7.2：备份里「附件 / 头像文件」的**路径换算**。
 *
 * ## 为什么要有这一层
 * 附件与头像是**文件**，不是数据库里的行。它们存的位置是本机的绝对路径：
 *
 * - 附件：`filesDir/attachments/{uuid}.jpg`（[com.example.personalassistant.core.storage.AttachmentStore]）
 * - 头像：`filesDir/avatars/{uuid}.jpg`（[com.example.personalassistant.feature.profile.data.AvatarStorageImpl]）
 *
 * 数据库里存的是 `file:///data/user/0/<包名>/files/attachments/{uuid}.jpg` 这种**绝对路径**。
 * 绝对路径**不能**进备份 —— 换一台设备，`/data/user/0/别的包名/` 根本不存在，
 * 备份里的附件引用全部指向空气。
 *
 * 所以备份里存**相对路径**（跟 ZIP 内路径一致）：
 * ```
 * files/attachments/{uuid}.jpg
 * files/avatars/{uuid}.jpg
 * ```
 * 导入时再按**本机**的 `filesDir` 还原成绝对路径。
 *
 * ## 老备份怎么办（formatVersion ≤ 5）
 * 老备份里的 `attachmentUri` / `avatarUri` 就是绝对路径，而且**老备份本来就没带文件**
 * （Phase 30 P7.2 之前文件不进备份）。所以老备份导入时：
 * - 看着像绝对路径 → **原样保留**（不换算）—— 换算也换不出来，文件根本不在备份里；
 * - 相对路径 → 换算成本机绝对路径。
 *
 * 判据见 [looksAbsolute]，分流见
 * [com.example.personalassistant.core.backup.files.BackupFilePayloadMapper.toLocalUri]。
 *
 * ## 为什么要手工解析 `file://` 而不用 `android.net.Uri`
 * `android.net.Uri` 在 JVM 单测里是 stub（`isReturnDefaultValues = true` 时返回 null），
 * 路径换算这一层必须能在纯 JVM 里测 —— 所以这里只用字符串操作。
 * 格式与 Android 的 `Uri.fromFile(file).toString()` 逐字一致（`file://` + 绝对路径）。
 */
object BackupFilePaths {

    /** 备份里文件区段的根目录（ZIP 内路径） */
    const val REL_ROOT: String = "files"

    /** 附件在 ZIP 内的目录 */
    const val REL_ATTACHMENTS: String = "$REL_ROOT/attachments"

    /** 头像在 ZIP 内的目录 */
    const val REL_AVATARS: String = "$REL_ROOT/avatars"

    /** 附件在本机 `filesDir` 下的子目录名 */
    const val SUBDIR_ATTACHMENTS: String = "attachments"

    /** 头像在本机 `filesDir` 下的子目录名 */
    const val SUBDIR_AVATARS: String = "avatars"

    /** 本机附件目录在 `filesDir` 下的相对路径（与 ZIP 内路径同构，便于对照） */
    const val LOCAL_ATTACHMENTS: String = "$REL_ROOT/$SUBDIR_ATTACHMENTS"

    /** 本机头像目录在 `filesDir` 下的相对路径 */
    const val LOCAL_AVATARS: String = "$REL_ROOT/$SUBDIR_AVATARS"

    /** `file://` scheme 前缀 */
    private const val FILE_SCHEME = "file://"

    /** 备份里文件属于哪一类 */
    enum class FileKind(val subdir: String) {
        /** 记账附件（`transactions.attachmentUri`） */
        ATTACHMENTS(SUBDIR_ATTACHMENTS),

        /** 账户头像（`user_profiles.avatarUri`） */
        AVATARS(SUBDIR_AVATARS),
    }

    /** 解析出来的相对路径 */
    data class ParsedFile(val kind: FileKind, val fileName: String)

    /**
     * 本机绝对 `file://` URI → 备份里的相对路径。
     *
     * @return `files/attachments/x.jpg` / `files/avatars/x.jpg`；
     *   不是本 app 管理的附件 / 头像（或格式不认识）时返回 null
     */
    fun toRelativePath(absoluteUri: String): String? {
        val path = localPathOf(absoluteUri) ?: return null
        val segments = path.split('/').filter { it.isNotEmpty() }
        // 从后往前找相邻的 "files" + ("attachments" | "avatars") 两段
        for (i in segments.size - 2 downTo 0) {
            if (segments[i] != REL_ROOT) continue
            val kind = when (segments[i + 1]) {
                SUBDIR_ATTACHMENTS -> FileKind.ATTACHMENTS
                SUBDIR_AVATARS -> FileKind.AVATARS
                else -> null
            } ?: continue
            val fileName = segments.getOrNull(i + 2) ?: return null
            if (fileName.isEmpty()) return null
            return "$REL_ROOT/${kind.subdir}/$fileName"
        }
        return null
    }

    /**
     * 备份里的相对路径 → （类别 + 文件名）。
     *
     * ## 路径穿越防护
     * 文件名必须是**单一段**：不能含 `/` 或 `\`，也不能是 `.` / `..`。
     * 恶意备份可以往 `files/attachments/../../databases/app.db` 这种路径塞东西 ——
     * 这里直接判非法（返回 null），写盘那一层还会再查一次规范化路径。
     */
    fun parseRelativePath(relativePath: String): ParsedFile? {
        if (!relativePath.startsWith("$REL_ROOT/")) return null
        val rest = relativePath.removePrefix("$REL_ROOT/")
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val dir = rest.substring(0, slash)
        val fileName = rest.substring(slash + 1)
        val kind = when (dir) {
            SUBDIR_ATTACHMENTS -> FileKind.ATTACHMENTS
            SUBDIR_AVATARS -> FileKind.AVATARS
            else -> return null
        }
        if (!isSafeFileName(fileName)) return null
        return ParsedFile(kind, fileName)
    }

    /**
     * 这个字符串「看起来像绝对路径」吗？
     *
     * 用来分流新老两种备份里的 `attachmentUri` / `avatarUri`：
     * - 绝对路径 → 老备份口径，**原样保留**
     * - 相对路径 → 新备份口径，换算成本机绝对路径
     */
    fun looksAbsolute(uriString: String): Boolean {
        if (uriString.startsWith(FILE_SCHEME)) return true
        if (uriString.startsWith("/")) return true
        // 其它带 scheme 的 URI（content:// 等）也按绝对路径处理
        val schemeEnd = uriString.indexOf("://")
        return schemeEnd > 0
    }

    /**
     * `file://` URI → 本机绝对路径；不是 `file://` 时返回 null。
     *
     * ⚠️ 反斜杠会被归一化成正斜杠：Android 上 `File.absolutePath` 本来就是正斜杠，
     * 但 JVM 单测跑在 Windows 上时是反斜杠 —— 不归一化就切不出 `files/attachments` 这两段目录。
     */
    fun localPathOf(uriString: String): String? {
        if (!uriString.startsWith(FILE_SCHEME)) return null
        val path = uriString.removePrefix(FILE_SCHEME).replace('\\', '/')
        return path.takeIf { it.isNotEmpty() }
    }

    /**
     * 本机绝对 `file://` URI（与 `Uri.fromFile(file).toString()` 同格式）。
     *
     * @param baseDir 目标目录（本机的 attachments / avatars 目录）
     */
    fun absoluteUriFor(baseDir: File, kind: FileKind, fileName: String): String =
        FILE_SCHEME + File(baseDir, fileName).absolutePath

    /** 文件名是否「安全」（单一段、非相对路径符号） */
    fun isSafeFileName(fileName: String): Boolean {
        if (fileName.isEmpty()) return false
        if (fileName.contains('/') || fileName.contains('\\')) return false
        if (fileName == "." || fileName == "..") return false
        return true
    }
}
