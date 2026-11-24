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
     */
    fun decodeTables(
        tableBytes: Map<String, ByteArray>,
        json: Json,
    ): Map<String, List<Any?>> {
        val result = LinkedHashMap<String, List<Any?>>(BackupTableCodecs.TABLE_CODECS.size)
        for (codec in BackupTableCodecs.TABLE_CODECS) {
            result[codec.tableName] = codec.decodeRows(tableBytes, json)
        }
        return result
    }

    /**
     * 解码成 [BackupPayload]（两条读路径共用）。
     *
     * @param tableBytes 表名 → 该表 JSON 的字节
     * @param json 反序列化用的 Json
     */
    fun decode(
        tableBytes: Map<String, ByteArray>,
        json: Json,
    ): BackupPayload {
        val builder = BackupPayloadBuilder()
        for (codec in BackupTableCodecs.TABLE_CODECS) {
            codec.applyTo(builder, tableBytes, json)
        }
        return builder.build()
    }
}
