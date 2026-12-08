package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 30 P6.5：Migration 25 → 26 真跑测试
 *
 * ## 这个文件验证什么（JVM 层做不到的部分）
 *
 * [Migration_25_26] 做两件事：
 * 1. 新建 `course_session_exceptions`（课时例外：停课 / 改期）
 * 2. `events` 加两列 `linkedCourseId` / `linkedCourseDate`（「课程 → 日历事件」的幂等键）
 *
 * JVM 单测只能断言「SQL 语句形状对」；这里验证「在真实 SQLite 上按序执行成功，
 * 且结果符合 Room schema 校验 + 数据语义正确」：
 *
 * 1. `helper.runMigrationsAndValidate(TEST_DB, 26, true, MIGRATION_25_26)` —— 迁移跑通，
 *    且迁移后的实际表结构与导出的 26.json 完全一致
 *    （列 / 索引 / 外键任一不符即抛异常，**与线上闪退的栈完全一致**）
 * 2. `course_session_exceptions` 八列齐全，NOT NULL / 可空正确，**没有任何一列带 DEFAULT**
 * 3. 三条索引都在（`index_course_session_exceptions_courseId` /
 *    `index_course_session_exceptions_courseId_date` / `index_events_linkedCourseId_linkedCourseDate`）
 * 4. `events` 两列加上，且**存量行的两列都是 NULL**（不是从课程生成的）
 * 5. **外键生效**：删课连带删例外记录（需 `PRAGMA foreign_keys = ON`）
 * 6. **`(courseId, date)` 唯一索引生效**：同课程同日期撞 UNIQUE
 *
 * ## 运行前提
 *
 * 需要连接的设备或模拟器（`adb devices` 非空）。
 * 没有在线设备时，本文件**只能保证编译通过**（含 D8 dex），跑不了真机。
 * 跑法：
 * ```
 * ./gradlew -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.core.database.Migration_25_26Test connectedDebugAndroidTest
 * ```
 *
 * ## 为什么用 MigrationTestHelper(context, AppDatabase::class.java) 而不是 createMigrationTestDriver
 *
 * Room 导出的 schema 目录是**数据库类全名**（app/schemas/com.example...AppDatabase/25.json），
 * 而 createMigrationTestDriver 按**数据库文件名**找 assets（personal_assistant.db/25.json），
 * 两者对不上会报「Could not find database schema」。2.6.1 的类名重载才是正确用法。
 *
 * ## 为什么测试名不用反引号空格写法
 *
 * DEX 035（minSdk 26 对应的版本）不允许方法名含空格，会直接 `dexBuilderDebugAndroidTest FAILED`。
 * 所以仪表测试一律用 camelCase 方法名 + 注释描述意图。
 */
@RunWith(AndroidJUnit4::class)
class Migration_25_26Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    /**
     * 25→26：例外表建出来了 + events 两列加上 + 存量数据不动 + 外键与唯一索引都生效。
     */
    @Test
    fun migrate25To26CreatesExceptionsTableAndEventColumns() {
        // ===== 1. 造一份 v25 结构的库，塞入存量课程与事件 =====
        val db25 = helper.createDatabase(TEST_DB, 25)
        db25.apply {
            // 一门课（v25 的 courses 形状与 v26 完全一致，迁移不动这张表）
            execSQL(
                "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                    "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                    "VALUES (1, '高等数学 A', '李老师', '教三 201', 1, 480, 525, 4280391411, " +
                    "NULL, '1-16', 15, NULL, 4.0, 4.0, 1000, 1000)",
            )
            // 一个 v25 时代的老事件（还没有 linkedCourseId / linkedCourseDate 两列）
            execSQL(
                "INSERT INTO events (id, title, date, categoryId, isAllDay, startTime, endTime, " +
                    "color, reminder, note, category, linkedTaskId, rrule, createdAt, updatedAt) " +
                    "VALUES (1, '旧事件', 1000, NULL, 0, 1100, 1200, 4280391411, NULL, NULL, NULL, " +
                    "NULL, NULL, 1000, 1000)",
            )
        }
        db25.close()

        // ===== 2. 跑迁移并向 Room 校验 schema（结构性错误在这里就会炸）=====
        val db26 = helper.runMigrationsAndValidate(TEST_DB, 26, true, MIGRATION_25_26)

        // ===== 3. course_session_exceptions：八列齐全、可空正确、没有任何一列带 DEFAULT =====
        db26.query("PRAGMA table_info(`course_session_exceptions`)").use { c ->
            val columns = mutableMapOf<String, Pair<Int, String?>>() // name -> (notNull, dflt_value)
            while (c.moveToNext()) {
                columns[c.getString(1)] = c.getInt(3) to c.getString(4)
            }
            assertEquals(
                "course_session_exceptions 必须有八列",
                listOf(
                    "courseId", "date", "id", "movedEndTime", "movedStartTime",
                    "movedToDate", "note", "type",
                ),
                columns.keys.sorted(),
            )
            assertEquals("id 必须是 NOT NULL", 1, columns.getValue("id").first)
            assertEquals("courseId 必须是 NOT NULL", 1, columns.getValue("courseId").first)
            assertEquals("date 必须是 NOT NULL", 1, columns.getValue("date").first)
            assertEquals("type 必须是 NOT NULL", 1, columns.getValue("type").first)
            assertEquals("movedToDate 必须可空", 0, columns.getValue("movedToDate").first)
            assertEquals("movedStartTime 必须可空", 0, columns.getValue("movedStartTime").first)
            assertEquals("movedEndTime 必须可空", 0, columns.getValue("movedEndTime").first)
            assertEquals("note 必须可空", 0, columns.getValue("note").first)
            // Room 拿 PRAGMA 的 dflt_value 与实体的 defaultValue 比对 —— 两侧都必须没有
            // columns 的值是 Pair(notNull, dflt_value) ——
            // 解构出来的第二个分量是**整个 Pair**，不是 dflt_value 本身。
            // 跟 null 比当然不等：那是断言写错了，不是 schema 有问题。
            columns.forEach { (name, notNullAndDefault) ->
                assertEquals("列 $name 不得带 DEFAULT", null, notNullAndDefault.second)
            }
        }

        // ===== 4. 三条索引都在 =====
        db26.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'course_session_exceptions'",
        ).use { c ->
            val indexNames = mutableSetOf<String>()
            while (c.moveToNext()) indexNames += c.getString(0)
            assertTrue(
                "必须有 index_course_session_exceptions_courseId，实际：$indexNames",
                indexNames.contains("index_course_session_exceptions_courseId"),
            )
            assertTrue(
                "必须有 index_course_session_exceptions_courseId_date，实际：$indexNames",
                indexNames.contains("index_course_session_exceptions_courseId_date"),
            )
        }
        db26.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'events'",
        ).use { c ->
            val indexNames = mutableSetOf<String>()
            while (c.moveToNext()) indexNames += c.getString(0)
            assertTrue(
                "必须有 index_events_linkedCourseId_linkedCourseDate，实际：$indexNames",
                indexNames.contains("index_events_linkedCourseId_linkedCourseDate"),
            )
        }

        // ===== 5. events 两列加上，且存量行的两列都是 NULL =====
        db26.query("PRAGMA table_info(`events`)").use { c ->
            val columns = mutableMapOf<String, Pair<Int, String?>>()
            while (c.moveToNext()) {
                columns[c.getString(1)] = c.getInt(3) to c.getString(4)
            }
            assertTrue("events 必须有 linkedCourseId 列", columns.containsKey("linkedCourseId"))
            assertTrue("events 必须有 linkedCourseDate 列", columns.containsKey("linkedCourseDate"))
            assertEquals("linkedCourseId 必须可空", 0, columns.getValue("linkedCourseId").first)
            assertEquals("linkedCourseDate 必须可空", 0, columns.getValue("linkedCourseDate").first)
            // 可空新列不带 DEFAULT —— 存量行自然是 NULL（= 不是从课程生成的）
            assertEquals("linkedCourseId 不得带 DEFAULT", null, columns.getValue("linkedCourseId").second)
            assertEquals("linkedCourseDate 不得带 DEFAULT", null, columns.getValue("linkedCourseDate").second)
        }
        db26.query("SELECT linkedCourseId, linkedCourseDate FROM events WHERE id = 1").use { c ->
            assertTrue("旧事件必须还在", c.moveToFirst())
            assertTrue("linkedCourseId 应为 NULL", c.isNull(0))
            assertTrue("linkedCourseDate 应为 NULL", c.isNull(1))
        }

        // ===== 6. 外键生效：删课连带删例外记录 =====
        //
        // ⚠️ 必须先显式开启外键强制：Android 的 SQLiteDatabase **默认不开** foreign_keys，
        // MigrationTestHelper 返回的是裸连接，不像 Room 的 RoomOpenHelper 会自己开。
        // 另：PRAGMA foreign_keys 在事务内是 no-op，必须放在迁移事务已提交之后的现在。
        db26.execSQL("PRAGMA foreign_keys = ON")
        assertEquals(
            "外键强制应已开启（否则下面两条断言会失真）",
            1,
            foreignKeysEnabled(db26),
        )
        db26.execSQL(
            "INSERT INTO `course_session_exceptions` (`courseId`, `date`, `type`, `note`) " +
                "VALUES (1, 2000, 0, '期中考停课')",
        )
        assertEquals(1, countRows(db26, "course_session_exceptions"))
        db26.execSQL("DELETE FROM courses WHERE id = 1")
        assertEquals("删课必须连带删掉例外记录", 0, countRows(db26, "course_session_exceptions"))

        // ===== 7. (courseId, date) 唯一索引生效：一门课一天最多一条例外 =====
        db26.execSQL(
            "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                "VALUES (2, '体育', '王老师', '操场', 3, 810, 855, 4280391411, " +
                "NULL, NULL, 15, NULL, 1.0, 3.0, 2000, 2000)",
        )
        db26.execSQL(
            "INSERT INTO `course_session_exceptions` (`courseId`, `date`, `type`) VALUES (2, 3000, 1)",
        )
        assertTrue(
            "同课程同日期应撞 UNIQUE",
            runsThrowing {
                db26.execSQL(
                    "INSERT INTO `course_session_exceptions` (`courseId`, `date`, `type`) VALUES (2, 3000, 0)",
                )
            },
        )
        assertEquals(1, countRows(db26, "course_session_exceptions"))

        db26.close()
    }

    /** 25→26：空库（一条课程都没有）也能安全迁移 */
    @Test
    fun migrate25To26IsSafeForFreshV25DatabaseWithoutAnyRows() {
        // MigrationTestHelper 用 25.json 重建库，**不会**调用 RoomDatabase.Callback.seed。
        // 所以 v25 库是空的 —— 迁移必须不抛异常，且例外表照样建出来。
        val db25 = helper.createDatabase(TEST_DB, 25)
        db25.close()

        val db26 = helper.runMigrationsAndValidate(TEST_DB, 26, true, MIGRATION_25_26)
        assertEquals(0, countRows(db26, "courses"))
        assertEquals(0, countRows(db26, "course_session_exceptions"))
        db26.close()
    }

    // ===== helpers =====

    private fun foreignKeysEnabled(db: androidx.sqlite.db.SupportSQLiteDatabase): Int =
        db.query("PRAGMA foreign_keys").use { c ->
            if (c.moveToFirst()) c.getInt(0) else -1
        }

    private fun countRows(db: androidx.sqlite.db.SupportSQLiteDatabase, table: String): Int =
        db.query("SELECT COUNT(*) FROM $table").use { c ->
            if (c.moveToFirst()) c.getInt(0) else -1
        }

    private fun runsThrowing(block: () -> Unit): Boolean =
        try {
            block()
            false
        } catch (t: Throwable) {
            true
        }

    private companion object {
        const val TEST_DB = "migration-25-26-test"
    }
}
