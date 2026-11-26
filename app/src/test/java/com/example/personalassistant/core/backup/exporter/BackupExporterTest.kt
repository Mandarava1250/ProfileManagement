package com.example.personalassistant.core.backup.exporter

import com.example.personalassistant.core.backup.crypto.BackupEncryption
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.validator.BackupValidator
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * Phase 8 Sub-step 4：BackupExporter round-trip 单元测试
 *
 * 验证 export 行为：写入 ZIP 字节流 + 读取 ZIP 检查结构
 */
class BackupExporterTest {

    private fun json(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun `export 空 payload 输出有效 ZIP 结构`() {
        val exporter = BackupExporter(json())
        val outputStream = ByteArrayOutputStream()
        val result = exporter.export(BackupPayload(), outputStream, BackupEncryption.Plaintext)
        assertTrue("导出应该成功：$result", result is BackupResult.Success)

        val zipBytes = outputStream.toByteArray()
        assertTrue("ZIP 不为空", zipBytes.isNotEmpty())

        // 解压检查
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name] = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }
        assertTrue("包含 manifest.json", entries.containsKey("manifest.json"))
        assertTrue("包含 checksums.json", entries.containsKey("checksums.json"))
        assertTrue("包含 data/semesters.json", entries.containsKey("data/semesters.json"))
        assertTrue("包含 data/tasks.json", entries.containsKey("data/tasks.json"))
    }

    @Test
    fun `export 24 张表 JSON 都写入`() {
        val exporter = BackupExporter(json())
        val outputStream = ByteArrayOutputStream()
        val result = exporter.export(BackupPayload(), outputStream, BackupEncryption.Plaintext)
        assertTrue(result is BackupResult.Success)

        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(outputStream.toByteArray())).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name] = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }

        // 验证 23 张表的 JSON 都存在
        // （Phase 16：-sub_tasks +task_lists +event_categories +student_profile；
        //   Phase 23：+habits +habit_checkins；
        //   批次 C：+coin_pools；
        //   批次 D：+coin_pool_settlements；
        //   Phase 28 P2：+course_sessions；
        //   Phase 30：+course_records；
        //   Phase 30 记账改造：+category_budgets）
        val expectedTables = listOf(
            "user_profiles", "semesters", "courses", "course_sessions", "course_records",
            "course_session_exceptions", "tags",
            "task_lists", "tasks",
            "task_tag_cross_ref", "events", "event_categories", "categories",
            "category_budgets",
            "monthly_budgets", "daily_pools", "transactions", "holidays",
            "student_profile", "habits", "habit_checkins", "coin_pools",
            "coin_pool_settlements",
        )
        expectedTables.forEach { table ->
            assertTrue("包含 data/$table.json", entries.containsKey("data/$table.json"))
            // 空表也是有效 JSON 数组
            assertTrue("$table 应为空数组 JSON", String(entries["data/$table.json"]!!).trim() == "[]")
        }
        // 表清单与实际写出的 ZIP 条目一一对应（漏写一张表 = 用户备份静默丢数据）
        assertEquals(
            "ZIP 里的 data/*.json 数量应与 DEFAULT_TABLES 一致",
            BackupManifest.DEFAULT_TABLES.size,
            entries.keys.count { it.startsWith("data/") },
        )
    }

    /**
     * Phase 28 P2：课时表必须**进出都在**备份里
     *
     * 漏了课时表 = 导出的备份恢复后课程变成「没有课时」，
     * 用户的一门课三个时段会退化成一个。
     *
     * Phase 28 P10：课时的教师 / 地点也要跟着进出（备份格式升到 v4）。
     */
    @Test
    fun `export 写出的 course_sessions 内容与输入一致`() {
        val exporter = BackupExporter(json())
        val session = CourseSessionEntity(
            id = 7L,
            courseId = 1L,
            sortOrder = 1,
            dayOfWeek = 3,
            startTime = 600,
            endTime = 690,
            teacher = "外教 Tom",
            location = "外教楼 301",
        )
        val outputStream = ByteArrayOutputStream()
        val result = exporter.export(
            BackupPayload(courseSessions = listOf(session)),
            outputStream,
            BackupEncryption.Plaintext,
        )
        assertTrue(result is BackupResult.Success)

        var jsonBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(outputStream.toByteArray())).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (entry.name == "data/course_sessions.json") {
                    jsonBytes = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }
        assertNotNull("必须写出 data/course_sessions.json", jsonBytes)

        val decoded = json().decodeFromString(
            ListSerializer(CourseSessionEntity.serializer()),
            jsonBytes!!.toString(Charsets.UTF_8),
        )
        assertEquals(1, decoded.size)
        assertEquals(session, decoded[0])
    }

    /**
     * Phase 30：成绩记录表必须**进出都在**备份里
     *
     * 漏了成绩记录表 = 导出的备份恢复后成绩历史整个清零，
     * 用户攒了一学期的绩点与加权平均分全没了 —— 而且**静默**：
     * 备份文件大小、条目数都看不出异常，只有用户发现「我刚录的成绩呢」才知道。
     */
    @Test
    fun `export 写出的 course_records 内容与输入一致`() {
        val exporter = BackupExporter(json())
        val record = CourseRecordEntity(
            id = 11L,
            courseId = 3L,
            semester = "2026 秋",
            score = 92.5,
            credit = 4.0,
            type = "FINAL",
            recordedAt = 1_700_000_000_000L,
            note = "期末卷",
        )
        val outputStream = ByteArrayOutputStream()
        val result = exporter.export(
            BackupPayload(courseRecords = listOf(record)),
            outputStream,
            BackupEncryption.Plaintext,
        )
        assertTrue(result is BackupResult.Success)

        var jsonBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(outputStream.toByteArray())).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (entry.name == "data/course_records.json") {
                    jsonBytes = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }
        assertNotNull("必须写出 data/course_records.json", jsonBytes)

        val decoded = json().decodeFromString(
            ListSerializer(CourseRecordEntity.serializer()),
            jsonBytes!!.toString(Charsets.UTF_8),
        )
        assertEquals(1, decoded.size)
        assertEquals(record, decoded[0])
        // 关键字段逐个钉住（避免「塞进去了但值串了」）
        assertEquals(3L, decoded[0].courseId)
        assertEquals(92.5, decoded[0].score, 0.0001)
        assertEquals(4.0, decoded[0].credit, 0.0001)
        assertEquals("FINAL", decoded[0].type)
    }

    /**
     * Phase 30 记账改造：固定支出表必须真的被写进 ZIP（漏一处 = 备份丢数据）
     *
     * 断言的是**内容**（不只是「文件存在」）——
     * 空数组也能写出一个文件，那说明数据根本没进去。
     */
    @Test
    fun `export 写出的 recurring_expenses 内容与输入一致`() {
        val exporter = BackupExporter(json())
        val expense = RecurringExpenseEntity(
            id = 12L,
            accountId = 1L,
            categoryId = 3L,
            name = "房租",
            // Phase 31 3.3：Entity 金额存**分** —— 2000.0 元 = 200000 分
            amount = 200000L,
            dayOfMonth = 1,
            enabled = true,
            lastGeneratedYearMonth = "2026-10",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
        )
        val outputStream = ByteArrayOutputStream()
        val result = exporter.export(
            BackupPayload(recurringExpenses = listOf(expense)),
            outputStream,
            BackupEncryption.Plaintext,
        )
        assertTrue(result is BackupResult.Success)

        var jsonBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(outputStream.toByteArray())).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                if (entry.name == "data/recurring_expenses.json") {
                    jsonBytes = zipIn.readBytes()
                }
                entry = zipIn.nextEntry
            }
        }
        assertNotNull("必须写出 data/recurring_expenses.json", jsonBytes)

        val decoded = json().decodeFromString(
            ListSerializer(RecurringExpenseEntity.serializer()),
            jsonBytes!!.toString(Charsets.UTF_8),
        )
        assertEquals(1, decoded.size)
        assertEquals(expense, decoded[0])
        // 关键字段逐个钉住（避免「塞进去了但值串了」）
        assertEquals(3L, decoded[0].categoryId)
        assertEquals("房租", decoded[0].name)
        assertEquals(200000L, decoded[0].amount)
        assertEquals(1, decoded[0].dayOfMonth)
        assertEquals(true, decoded[0].enabled)
        // 水位线必须一起备份：丢了它 → 恢复后同一个账期月会重复生成
        assertEquals("2026-10", decoded[0].lastGeneratedYearMonth)
    }

    /**
     * Phase 31：导出 → 校验 的**端到端**一致性。
     *
     * ## 为什么必须有这个测试
     *
     * 导出端写的表名（`writeBytes(zipOut, "user_profiles", ...)` 里的**字面量**）
     * 与 `manifest.tables`（`BackupTableCodecs.TABLE_CODECS` 映射出来的 `TABLE_NAMES`）
     * 来自**两处独立来源**。
     *
     * 上面那个测试只比对了**数量** —— 「数量对、名字错」它抓不到。
     * 而 Phase 31 给 validator 加了**双向校验**（manifest.tables ↔ checksums 必须一致），
     * 两边一旦漂移，**每一份真备份**都会被拒 ——
     * 用户看到的是「导出成功但恢复不了」，且没有任何线索指向原因。
     *
     * 这个测试直接把真导出的字节喂给 validator —— 漂移就红。
     */
    @Test
    fun `导出的备份能通过 validator 的双向校验`() {
        val exporter = BackupExporter(json())
        val outputStream = ByteArrayOutputStream()
        val result = exporter.export(BackupPayload(), outputStream, BackupEncryption.Plaintext)
        assertTrue("导出应该成功：$result", result is BackupResult.Success)

        val validator = BackupValidator(json())
        val validated = validator.validateAndExtract(
            ZipInputStream(ByteArrayInputStream(outputStream.toByteArray())),
        )
        assertTrue("真备份必须能通过校验，实际=$validated", validated is BackupResult.Success)
    }

    @Test
    fun `export IO 异常返回 Failure`() {
        val exporter = BackupExporter(json())
        // 模拟一个会立即抛错的 OutputStream
        val failingStream = object : java.io.OutputStream() {
            override fun write(b: Int) {
                throw java.io.IOException("test failure")
            }
        }

        val result = exporter.export(BackupPayload(), failingStream, BackupEncryption.Plaintext)
        when (result) {
            is BackupResult.Failure -> assertEquals(BackupError.EXPORT_FAILED, result.error)
            else -> error("应该失败")
        }
    }

}
