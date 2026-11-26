package com.example.personalassistant.core.backup.model

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Phase 2.8：备份 / 恢复的**体积上限**。
 *
 * ## 为什么要有上限
 *
 * 恢复一份备份 = 读文件 → 解密 → 解压 → 全部塞进内存。
 * 这条链路以前**完全没有上限**：
 * - [com.example.personalassistant.core.backup.crypto.BackupContainerReader.readPlainZip]
 *   用 `input.readBytes()` 把整个文件读进内存；
 * - [com.example.personalassistant.core.backup.validator.BackupValidator] 用
 *   `zipIn.readBytes()` 把每个条目读进内存，四张 map 全程常驻；
 * - 导出侧的加密路径先在内存里生成完整 ZIP + 完整容器。
 *
 * 于是一个「压缩比 1000:1 的小文件」（zip bomb）就能把手机撑到 OOM ——
 * 用户看到的现象是「App 被系统杀掉」，跟「这个备份有问题」八竿子打不着。
 *
 * ## 上限之间的一致性要求
 *
 * **导出能产出的东西，导入必须能读回去**。所以这几个数不是各挑各的：
 *
 * | 常量 | 含义 | 约束 |
 * |---|---|---|
 * | [MAX_FILE_BYTES] | 备份文件本体（明文 ZIP / 加密容器） | > [MAX_EXPORT_UNCOMPRESSED_BYTES] |
 * | [MAX_ENTRY_BYTES] | 单个 ZIP 条目解压后 | ≤ [MAX_TOTAL_UNCOMPRESSED_BYTES] |
 * | [MAX_TOTAL_UNCOMPRESSED_BYTES] | 整个备份解压后总量 | ≥ [MAX_EXPORT_UNCOMPRESSED_BYTES] |
 * | [MAX_ATTACHMENT_BYTES] | 单个附件 / 头像 | ≤ [MAX_FILES_SECTION_BYTES] |
 * | [MAX_FILES_SECTION_BYTES] | `files/` 区段总量 | ≤ [MAX_EXPORT_UNCOMPRESSED_BYTES] |
 * | [MAX_EXPORT_UNCOMPRESSED_BYTES] | 导出 ZIP 未压缩总量 | ≤ [MAX_TOTAL_UNCOMPRESSED_BYTES] |
 *
 * 导出侧也按同一套数卡（见
 * [com.example.personalassistant.core.backup.exporter.BackupExporter]），
 * 所以「导出的备份自己导不回来」这种事不会发生。
 *
 * ## 超限了怎么办
 *
 * 一律**明确报错**，不静默截断 —— 静默截断等于「备份成功但数据缺了一块」，
 * 那比报错坏得多。用户看到的是「备份内容过大（上限 48 MB）」，
 * 而不是「备份文件损坏」。
 */
object BackupLimits {

    /**
     * 备份文件本体的上限（明文 ZIP 或加密容器 alike）。
     *
     * 读取时整份文件要进内存，所以这个数同时也是**内存峰值**的主要来源 ——
     * 别设太大。
     */
    const val MAX_FILE_BYTES: Long = 64L * 1024 * 1024

    /**
     * 单个 ZIP 条目解压后的上限（一张表的 JSON，或一个附件 / 头像）。
     *
     * 单条目的上限是 zip bomb 的第一道闸：一个条目解压就撑爆内存的备份，
     * 在这里就被挡住，内存里最多只有 [MAX_ENTRY_BYTES]。
     */
    const val MAX_ENTRY_BYTES: Long = 16L * 1024 * 1024

    /**
     * 整个备份**解压后**的总量上限。
     *
     * 这是第二道闸：所有条目的解压结果都要常驻内存（校验器要把它们交给导入器），
     * 所以这个数直接决定了导入路径的内存峰值。
     */
    const val MAX_TOTAL_UNCOMPRESSED_BYTES: Long = 48L * 1024 * 1024

    /**
     * 单个附件 / 头像的上限（导出侧）。
     *
     * 超限的处理是**跳过这个文件**（不是整体失败）——
     * 一张 20 MB 的图不该让用户「三年的流水也导不出来」。
     */
    const val MAX_ATTACHMENT_BYTES: Long = 8L * 1024 * 1024

    /**
     * `files/` 区段（附件 + 头像）的总量上限（导出侧）。
     *
     * 超限 → 整体导出失败（数据量确实已经超了，用户需要知道）。
     */
    const val MAX_FILES_SECTION_BYTES: Long = 24L * 1024 * 1024

    /**
     * 导出 ZIP 内所有条目**未压缩**字节的总量上限。
     *
     * 与 [MAX_TOTAL_UNCOMPRESSED_BYTES] 取同一个值 ——
     * 导出侧卡住总量，导入侧卡住总量，两边口径一致。
     */
    const val MAX_EXPORT_UNCOMPRESSED_BYTES: Long = 48L * 1024 * 1024

    /**
     * 把字节数写成人类看得懂的尺寸（用于错误文案）。
     */
    fun describeBytes(bytes: Long): String {
        val mb = bytes / (1024 * 1024)
        return if (mb >= 1) "$mb MB" else "${bytes / 1024} KB"
    }

    /**
     * 从 [stream] 读**最多** [limit] 字节。
     *
     * 与 `InputStream.readBytes()` 的区别：后者会把整个流读进内存（不设上限），
     * 这里一旦超过 [limit] 就抛 [BackupTooLargeException] ——
     * **在 OOM 之前失败**，而不是被 OOM 杀掉。
     *
     * 对 [java.util.zip.ZipInputStream] 同样有效：`read` 在当前条目末尾返回 -1，
     * 所以一次调用正好读一个条目。
     */
    fun readAtMost(stream: InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            total += read
            if (total > limit) {
                throw BackupTooLargeException(
                    "内容超过上限（${describeBytes(limit)}）",
                )
            }
            out.write(chunk, 0, read)
        }
        return out.toByteArray()
    }
}

/**
 * 内容超过 [BackupLimits] 里的体积上限时抛出。
 *
 * 导入侧把它翻译成 [BackupError.BACKUP_TOO_LARGE] + 一句人话，
 * 导出侧把它翻译成「备份内容过大，无法导出」。
 */
class BackupTooLargeException(message: String) : RuntimeException(message)
