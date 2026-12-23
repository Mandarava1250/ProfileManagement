package com.example.personalassistant.core.backup.decode

import com.example.personalassistant.feature.task.data.local.TaskEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LegacyTaskDecoderTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `v9 备份转换优先级并补充重复字段默认值`() {
        val input = """[{"title":"旧任务","priority":1,"repeatType":"weekly","repeatDays":"MONDAY,FRIDAY"}]""".encodeToByteArray()
        val output = LegacyTaskDecoder.rewrite(mapOf("tasks" to input), json, 9)
        val row = json.parseToJsonElement(output.getValue("tasks").decodeToString()).jsonArray.single().jsonObject
        assertEquals(3, row.getValue("priority").jsonPrimitive.int)
        assertEquals(1, row.getValue("repeatInterval").jsonPrimitive.int)
        assertEquals("weekly", row.getValue("repeatType").jsonPrimitive.content)
        assertEquals("MONDAY,FRIDAY", row.getValue("repeatDays").jsonPrimitive.content)
    }

    @Test
    fun `v9 自定义星期转换为按周重复`() {
        val input = """[{"title":"旧任务","priority":3,"repeatType":"daily","repeatDays":"MONDAY,FRIDAY"}]""".encodeToByteArray()
        val output = LegacyTaskDecoder.rewrite(mapOf("tasks" to input), json, 9)
        val row = json.parseToJsonElement(output.getValue("tasks").decodeToString()).jsonArray.single().jsonObject
        assertEquals("weekly", row.getValue("repeatType").jsonPrimitive.content)
        assertEquals(0, row.getValue("priority").jsonPrimitive.int)
    }

    @Test
    fun `v10 含自定义结束时间时仅补充标记`() {
        val input = """[{"priority":3,"repeatInterval":1,"startAt":100,"endAt":200}]""".encodeToByteArray()
        val output = LegacyTaskDecoder.rewrite(mapOf("tasks" to input), json, 10)
        val row = json.parseToJsonElement(output.getValue("tasks").decodeToString()).jsonArray.single().jsonObject
        assertEquals("true", row.getValue("hasCustomEndTime").jsonPrimitive.content)
    }

    @Test
    fun `v12 备份不做转换`() {
        val input = """[{"priority":5,"repeatInterval":2,"hasCustomEndTime":true,"reminderOffsetMinutes":10}]""".encodeToByteArray()
        val output = LegacyTaskDecoder.rewrite(mapOf("tasks" to input), json, 12)
        assertEquals(input, output.getValue("tasks"))
    }

    @Test
    fun `v13 task JSON without multi reminder field still decodes with legacy reminder`() {
        val task = json.decodeFromString<TaskEntity>(
            """{"id":8,"title":"旧提醒","priority":1,"isCompleted":false,"reminderTime":5000,"createdAt":100,"updatedAt":100}""",
        )
        assertNull(task.reminderRulesJson)
        assertEquals(5000L, task.reminderTime)
        assertEquals("旧提醒", task.title)
    }
}
