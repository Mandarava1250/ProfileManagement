package com.example.personalassistant.core.backup.files

import java.io.File

/**
 * Phase 30 P7.2：备份里附件 / 头像文件的**磁盘读写**。
 *
 * ## 为什么单独抽一层
 * 导出侧要读（把文件塞进 ZIP），导入侧要写（把文件落到本机存储目录）。
 * 两边的路径语义完全不同：
 * - 导出侧：从**数据库里的绝对路径**读（`file:///data/.../files/attachments/x.jpg`）
 * - 导入侧：往**本机存储目录**写（`filesDir/attachments/x.jpg`）
 *
 * 抽出来是为了让这层能在**纯 JVM** 里测 —— 项目没引 Robolectric，
 * `android.net.Uri` / `Context` 在单测里都是 stub。
 *
 * ## 路径穿越防护（写侧）
 * 备份文件是**外部输入** —— 恶意备份可以塞 `files/attachments/../../databases/app.db`。
 * 这里两道锁：
 * 1. [BackupFilePaths.parseRelativePath] 已经把「文件名含分隔符 / 是 `.` `..`」判掉；
 * 2. 落盘前再查一次**规范化路径**必须还在目标目录里（防符号链接 / 编码绕过）。
 */
object BackupFileStore {

    /**
     * 读出这个绝对 `file://` URI 指向的文件内容。
     *
     * @return 文件字节；不是 `file://` / 文件不存在 / 读失败时返回 null
     */
    fun readBytes(uriString: String): ByteArray? {
        val path = BackupFilePaths.localPathOf(uriString) ?: return null
        return runCatching {
            val file = File(path)
            if (file.isFile) file.readBytes() else null
        }.getOrNull()
    }

    /**
     * 这个绝对 `file://` URI 指向的文件**有多大**（字节）。
     *
     * 为什么要单独一个方法：导出侧要在**读之前**知道文件多大。
     * 先 `readBytes()` 再判断大小是没用的 —— 一个 500 MB 的附件已经进内存了，
     * OOM 早就发生了（`File.length()` 只是 stat，不占内存）。
     *
     * @return 文件字节数；不是 `file://` / 不是普通文件 / 读不到时返回 null
     */
    fun sizeOf(uriString: String): Long? {
        val path = BackupFilePaths.localPathOf(uriString) ?: return null
        return runCatching {
            val file = File(path)
            if (file.isFile) file.length() else null
        }.getOrNull()
    }

    /**
     * 把字节写进 [dir] 下的 [fileName]。
     *
     * @return 是否真的写成功
     */
    fun writeBytes(dir: File, fileName: String, bytes: ByteArray): Boolean {
        if (!BackupFilePaths.isSafeFileName(fileName)) return false
        return runCatching {
            if (!dir.exists() && !dir.mkdirs()) return@runCatching false
            val target = File(dir, fileName)
            // 第二道锁：规范化后的路径必须还在目标目录里
            if (!isInside(dir, target)) return@runCatching false
            target.writeBytes(bytes)
            true
        }.getOrDefault(false)
    }

    /** [target] 是否位于 [dir] 之内（按规范化路径比较） */
    fun isInside(dir: File, target: File): Boolean = runCatching {
        val dirPath = dir.canonicalPath
        val targetPath = target.canonicalPath
        targetPath.startsWith(dirPath + File.separator)
    }.getOrDefault(false)
}
