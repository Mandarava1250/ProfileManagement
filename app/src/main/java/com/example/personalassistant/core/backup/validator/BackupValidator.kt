package com.example.personalassistant.core.backup.validator

import com.example.personalassistant.core.backup.model.BackupChecksums
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupFormatVersion
import com.example.personalassistant.core.backup.model.BackupLimits
import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.model.BackupTooLargeException
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 8 Sub-step 4：备份校验器
 *
 * 校验三层：
 * 1. ZIP 物理层：能正确解析 ZIP（损坏 / 不完整 / 嵌套 zip 等）
 * 2. manifest 语义层：application / formatVersion / dbVersion / tables 必须合法
 * 3. checksum 数据层：每张表的 sha256 与 checksums.json 一致
 *
 * 用法：
 * ```
 * val stream = resolver.openInputStream(uri)!!
 * val zipIn = ZipInputStream(stream)
 * val result = validator.validate(zipIn, onPayloadBytes = { name, bytes -> /* cache */ })
 * ```
 *
 * 由于校验过程中需要消费 ZIP 数据流（一次只能读一次），校验器把读到的
 * manifest / checksums / 表 JSON 字节都通过回调暴露给上层（用于后续导入）。
 */
@Singleton
class BackupValidator @Inject constructor(
    @com.example.personalassistant.core.backup.di.BackupJson
    private val json: Json,
) : IBackupValidator {

    /**
     * 校验 + 抽取 manifest / checksums / 表 JSON 字节
     *
     * @param zipIn ZIP 输入流（消费完毕会关闭）
     * @param onPayload 回调（每读到一个 `data/` 区段的表条目调用一次）。
     *   **纯通知** —— 返回值被忽略，详见 [IBackupValidator] 的契约说明。
     * @return [ValidationBundle] 携带 manifest、checksums、所有表 JSON 字节
     */
    override fun validateAndExtract(
        zipIn: ZipInputStream,
        onPayload: (entryName: String, bytes: ByteArray) -> Boolean,
    ): BackupResult<ValidationBundle> {
        val manifestBytes = mutableMapOf<String, ByteArray>()
        val checksumsBytes = mutableMapOf<String, ByteArray>()
        val tableBytes = mutableMapOf<String, ByteArray>()
        // Phase 30 P7.2：附件 / 头像文件区段（`files/` 开头的条目）
        val fileBytes = mutableMapOf<String, ByteArray>()

        // Phase 2.8：解压后累计字节数。
        //
        // zip bomb 的杀伤力在**解压后**：一个几 MB 的 ZIP 能展开成几百 MB。
        // 单个条目的上限挡住「一个条目就撑爆」的情况，累计上限挡住
        // 「几百个正常条目加起来撑爆」的情况 —— 两者都要有。
        var totalUncompressedBytes = 0L

        var entry: ZipEntry? = zipIn.nextEntry
        while (entry != null) {
            if (!entry.isDirectory) {
                val name = entry.name
                // Phase 2.8：限量读。
                // 以前是 `zipIn.readBytes()` —— 整个条目无上限地进内存。
                val bytes = try {
                    BackupLimits.readAtMost(zipIn, BackupLimits.MAX_ENTRY_BYTES)
                } catch (e: BackupTooLargeException) {
                    return BackupResult.Failure(
                        BackupError.BACKUP_TOO_LARGE,
                        "备份条目过大：$name（上限 ${BackupLimits.describeBytes(BackupLimits.MAX_ENTRY_BYTES)}）",
                    )
                }
                totalUncompressedBytes += bytes.size
                if (totalUncompressedBytes > BackupLimits.MAX_TOTAL_UNCOMPRESSED_BYTES) {
                    return BackupResult.Failure(
                        BackupError.BACKUP_TOO_LARGE,
                        "备份内容过大（解压后上限 " +
                            "${BackupLimits.describeBytes(BackupLimits.MAX_TOTAL_UNCOMPRESSED_BYTES)}），" +
                            "文件可能已损坏",
                    )
                }

                when {
                    name == BackupFormatVersion.FILE_MANIFEST -> manifestBytes[name] = bytes
                    name == BackupFormatVersion.FILE_CHECKSUMS -> checksumsBytes[name] = bytes
                    // Phase 30 P7.2：文件区段 —— 路径原样保留（相对路径就是 ZIP 内路径）
                    name.startsWith("${BackupFormatVersion.DIR_FILES}/") -> fileBytes[name] = bytes
                    name.startsWith("${BackupFormatVersion.DIR_DATA}/") -> {
                        val tableName = name.removePrefix("${BackupFormatVersion.DIR_DATA}/").removeSuffix(".json")
                        tableBytes[tableName] = bytes
                        // Phase 2.8：纯通知。
                        //
                        // 以前这里写的是 `if (!onPayload(...)) { /* 只有注释 */ }` ——
                        // 空分支，回调返回 false 时**什么也没发生**，但接口文档却写着
                        // 「返回 false 表示跳过该条目」。契约与实现对不上。
                        // 现在以实现为准：这一行就是一次通知，返回值被忽略；
                        // 上面的 `tableBytes[tableName] = bytes` 无论如何都会执行
                        // —— 因为后面的 checksum 校验需要这个条目。
                        onPayload(name, bytes)
                    }
                }
            }
            entry = zipIn.nextEntry
        }

        // ===== 1. manifest 必须存在 =====
        val rawManifest = manifestBytes[BackupFormatVersion.FILE_MANIFEST]
            ?: return BackupResult.Failure(BackupError.INVALID_MANIFEST, "manifest.json 不存在")
        val manifest = try {
            json.decodeFromString(BackupManifest.serializer(), rawManifest.toString(Charsets.UTF_8))
        } catch (t: Throwable) {
            return BackupResult.Failure(
                BackupError.INVALID_MANIFEST,
                "manifest 解析失败：${t.message ?: t::class.java.simpleName}",
            )
        }

        // ===== 2. manifest 字段校验 =====
        val m = manifest
        if (m.application != BackupFormatVersion.APPLICATION) {
            return BackupResult.Failure(
                BackupError.INVALID_MANIFEST,
                "应用包名不匹配（expected=${BackupFormatVersion.APPLICATION}, actual=${m.application}）",
            )
        }
        if (m.formatVersion > BackupFormatVersion.FORMAT_VERSION) {
            return BackupResult.Failure(
                BackupError.INVALID_MANIFEST,
                "备份版本过新：formatVersion=${m.formatVersion}，当前仅支持 ≤ ${BackupFormatVersion.FORMAT_VERSION}",
            )
        }

        // ===== 3. checksums 必须存在 + 解析 =====
        val rawChecksums = checksumsBytes[BackupFormatVersion.FILE_CHECKSUMS]
            ?: return BackupResult.Failure(BackupError.CHECKSUM_MISMATCH, "checksums.json 不存在")
        val cs = try {
            json.decodeFromString(BackupChecksums.serializer(), rawChecksums.toString(Charsets.UTF_8))
        } catch (t: Throwable) {
            return BackupResult.Failure(
                BackupError.CHECKSUM_MISMATCH,
                "checksums 解析失败：${t.message ?: t::class.java.simpleName}",
            )
        }

        // ===== 4. manifest.tables 与 checksums 双向对照 =====
        //
        // Phase 31：**双向**校验。
        //
        // 修复前只做「单向」：遍历 checksums.json 里声明的表，
        // 逐个去 ZIP 里找数据、比对 sha256。找不到就报错。
        //
        // 问题在于：如果 manifest.json 和 checksums.json **一起**少了一张表
        // （文件被截断 / 被人为改过 / 导出端出了 bug），
        // 两个文件互相印证、看不出破绽 → **校验通过**。
        //
        // 后果：那张表的数据被静默丢弃，导入后用户发现
        // 「我的课程/成绩/流水怎么少了一截」，却完全不知道发生了什么。
        //
        // 所以要双向查：
        // - manifest 声明了但 checksums 没覆盖 → 拒绝（表数据没被校验过）
        // - checksums 覆盖了但 manifest 没声明 → 拒绝（表清单与校验清单不一致）
        val manifestTables = m.tables.toSet()
        val checksumTables = cs.checksums.keys.toSet()

        val missingChecksum = manifestTables - checksumTables
        if (missingChecksum.isNotEmpty()) {
            return BackupResult.Failure(
                BackupError.CHECKSUM_MISMATCH,
                "表 ${missingChecksum.joinToString()} 未被 checksum 覆盖（manifest 声明了但 checksums 里没有）",
            )
        }

        val notDeclared = checksumTables - manifestTables
        if (notDeclared.isNotEmpty()) {
            return BackupResult.Failure(
                BackupError.CHECKSUM_MISMATCH,
                "表 ${notDeclared.joinToString()} 不在 manifest 声明里（checksums 多出了表）",
            )
        }

        // ===== 5. 每张表 sha256 比对 =====
        for ((tableName, expectedHash) in cs.checksums) {
            val raw = tableBytes[tableName]
                ?: return BackupResult.Failure(
                    BackupError.CHECKSUM_MISMATCH,
                    "表 $tableName 缺失（manifest 声明但实际找不到）",
                )
            val actualHash = sha256Hex(raw)
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                return BackupResult.Failure(
                    BackupError.CHECKSUM_MISMATCH,
                    "表 $tableName checksum 不一致（expected=$expectedHash, actual=$actualHash）",
                )
            }
        }

        // ===== 6. manifest 声明的表必须在 ZIP 里真的存在 =====
        //
        // 前面第 5 步能覆盖「checksums 声明了但 ZIP 里没有」的情况。
        // 这一步补的是「manifest 声明了、checksums 也声明了、但 ZIP 条目名对不上」
        // —— 比如导出端把某张表写成了 `data/course_records_v2.json`
        // 而 manifest 写的是 `course_records`。
        for (tableName in manifestTables) {
            if (!tableBytes.containsKey(tableName)) {
                return BackupResult.Failure(
                    BackupError.CHECKSUM_MISMATCH,
                    "表 $tableName 在 ZIP 里找不到对应条目",
                )
            }
        }

        return BackupResult.Success(
            ValidationBundle(
                manifest = m,
                checksums = cs,
                tableBytes = tableBytes,
                // Phase 30 P7.2：附件 / 头像文件区段一并带出去
                fileBytes = fileBytes,
            )
        )
    }

    /**
     * sha256 → 16 进制小写
     */
    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }
}

/**
 * 校验通过后打包传递给 Importer 的中间结果
 */
data class ValidationBundle(
    val manifest: BackupManifest,
    val checksums: BackupChecksums,
    val tableBytes: Map<String, ByteArray>,
    /**
     * Phase 30 P7.2：附件 / 头像文件区段（ZIP 里 `files/` 开头的条目）。
     *
     * key 是**相对路径**（`files/attachments/x.jpg`），与 JSON 里存的路径一致。
     * 老备份没有这个区段 → 空 map。
     */
    val fileBytes: Map<String, ByteArray> = emptyMap(),
)
