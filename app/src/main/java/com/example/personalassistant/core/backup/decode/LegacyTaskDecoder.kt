package com.example.personalassistant.core.backup.decode

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** v12 以前的任务备份缺少部分新任务字段，按字段存在性转换；v12 起不再改写。 */
object LegacyTaskDecoder {
    fun rewrite(tableBytes: Map<String, ByteArray>, json: Json, formatVersion: Int?): Map<String, ByteArray> {
        if (formatVersion != null && formatVersion >= 12) return tableBytes
        val original = tableBytes["tasks"] ?: return tableBytes
        val rows = runCatching { json.parseToJsonElement(original.decodeToString()).jsonArray }.getOrNull()
            ?: return tableBytes
        var changed = false
        val updated = JsonArray(rows.map { row ->
            val value = row.jsonObject
            val needsPriority = "repeatInterval" !in value
            val needsEndFlag = "hasCustomEndTime" !in value
            val needsReminderOffset = "reminderOffsetMinutes" !in value
            if (!needsPriority && !needsEndFlag && !needsReminderOffset) return@map value
            changed = true
            val legacy = value["priority"]?.jsonPrimitive?.intOrNull ?: 1
            val priority = when (legacy) { 0 -> 1; 3 -> 0; 1 -> 3; 2 -> 2; 4 -> 4; else -> 1 }
            val days = value["repeatDays"]?.jsonPrimitive?.content
            val oldType = value["repeatType"]?.jsonPrimitive?.content
            val legacyStart = value["startAt"]?.jsonPrimitive?.content
            val legacyEnd = value["endAt"]?.jsonPrimitive?.content
            val changes = mutableMapOf<String, JsonPrimitive>()
            if (needsPriority) {
                changes["priority"] = JsonPrimitive(priority)
                changes["repeatInterval"] = JsonPrimitive(1)
                changes["repeatGeneratedCount"] = JsonPrimitive(0)
            }
            if (needsEndFlag) {
                changes["hasCustomEndTime"] = JsonPrimitive(legacyEnd != null && legacyEnd != legacyStart)
            }
            if (!days.isNullOrBlank() && oldType != null && oldType != "weekly") {
                changes["repeatType"] = JsonPrimitive("weekly")
            }
            JsonObject(value + changes)
        })
        if (!changed) return tableBytes
        return tableBytes + ("tasks" to json.encodeToString(JsonArray.serializer(), updated).encodeToByteArray())
    }
}
