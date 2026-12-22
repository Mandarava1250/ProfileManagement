package com.example.personalassistant.core.backup.decode

import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupPayloadBuilder
import com.example.personalassistant.core.backup.model.BackupTableCodecs
import kotlinx.serialization.json.Json

/**
 * Phase 30 P7.1：**备份解码的唯一入口**。
 *
 * ## 为什么要有这个类（根治项）
 * 备份有两条读路径：
 * - 整表替换：[com.example.personalassistant.core.backup.importer.BackupImporter.import]
 * - 预览后导入：[com.example.personalassistant.feature.settings.backup.BackupPreviewViewModel]
 *
 * 以前这两条路径**各自维护一份逐表解码清单**。P6.1 加 `course_session_exceptions` 时
 * 只改了 `BackupImporter`，忘了 `BackupPreviewViewModel` ——
 * 结果「恢复备份 → 预览后导入」会**静默丢掉课时例外表**：
 * 编译照过（字段有 `= emptyList()` 默认值），用户看到的预览是「0 行」，
 * 导入后那门课的调课/请假记录整个没了。
 *
 * 现在两条路径都调这里，表清单只有一份
 * （[BackupTableCodecs.TABLE_CODECS]，
 *  也就是 [com.example.personalassistant.core.backup.model.BackupManifest.DEFAULT_TABLES] 的来源）。
 *
 * ## 加一张表现在要改几处
 * **一处**：[BackupTableCodecs.TABLE_CODECS] 加一行。
 * （`BackupPayload` / `BackupPayloadBuilder` 各加一个字段是编译器会抓的，不算「清单」。）
 *
 * ## Phase 31 3.3：老备份的金额兼容
 *
 * 解码之前先过一遍 [LegacyMoneyDecoder]：老备份里金额的键名是 `amount`（单位：元），
 * 新备份是 `amountCents`（单位：分）。不改写的话，老备份的金额会**全部落 0**
 * （`ignoreUnknownKeys` 跳过老键 → 新键缺失 → 属性默认值 `0L`）——
 * 那是 9 张表 14 列的**静默错账**。
 *
 * @param formatVersion 备份的格式版本（`null` = 拿不到，例如预览路径）。
 *   它只是「要不要怀疑是老格式」的提示；真正的判据是**键名探测**，
 *   对新备份是恒等操作。
 */
object BackupPayloadDecoder {

    /**
     * 逐表解码：表名 → 该表的行列表。
     *
     * 单独暴露这个入口，是为了让守门测试能**按表名**断言
     * 「每一张表都解出来了」—— 只看 [BackupPayload] 的话，
     * 漏解一张表表现为「某个字段是空列表」，断言起来很绕。
     *
     * @param tableBytes 表名 → 该表 JSON 的字节（来自 ZIP 的 `data/<table>.json`）
     * @param json 反序列化用的 Json（与生产 DI 注入的同一个实例）
     * @param formatVersion 备份格式版本（`null` = 拿不到）
     */
    fun decodeTables(
        tableBytes: Map<String, ByteArray>,
        json: Json,
        formatVersion: Int? = null,
    ): Map<String, List<Any?>> {
        val effective = effectiveTableBytes(tableBytes, json, formatVersion)
        val result = LinkedHashMap<String, List<Any?>>(BackupTableCodecs.TABLE_CODECS.size)
        for (codec in BackupTableCodecs.TABLE_CODECS) {
            result[codec.tableName] = codec.decodeRows(effective, json)
        }
        return result
    }

    /**
     * 解码成 [BackupPayload]（两条读路径共用）。
     *
     * @param tableBytes 表名 → 该表 JSON 的字节
     * @param json 反序列化用的 Json
     * @param formatVersion 备份格式版本（`null` = 拿不到，例如预览路径）
     */
    fun decode(
        tableBytes: Map<String, ByteArray>,
        json: Json,
        formatVersion: Int? = null,
    ): BackupPayload {
        val effective = effectiveTableBytes(tableBytes, json, formatVersion)
        val builder = BackupPayloadBuilder()
        for (codec in BackupTableCodecs.TABLE_CODECS) {
            codec.applyTo(builder, effective, json)
        }
        return builder.build()
    }

    /**
     * 老备份金额改写（Phase 31 3.3）。
     *
     * 判据是 [LegacyMoneyDecoder] 里的两条：
     * - `formatVersion ≤ 7`（或拿不到版本号）→ 老格式 → **必须**改写；
     * - `formatVersion ≥ 8` → 新格式 → 里面根本没有老键名 → 改写是恒等的，跳过。
     *
     * ⚠️ 拿不到版本号的那条路径（「预览后导入」）会退化成**键名探测** ——
     * 老备份在那条路径上同样必须能被救回来（见 [LegacyMoneyDecoder] 的类注释）。
     */
    private fun effectiveTableBytes(
        tableBytes: Map<String, ByteArray>,
        json: Json,
        formatVersion: Int?,
    ): Map<String, ByteArray> = LegacyTaskDecoder.rewrite(
        LegacyMoneyDecoder.rewrite(tableBytes, json, formatVersion), json, formatVersion,
    )
}
