package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.personalassistant.core.academic.CourseRecordDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 30：Migration 22 → 23 真跑测试（新建 `course_records` 成绩记录表）
 *
 * ## 这个文件验证什么（JVM 层做不到的部分）
 *
 * JVM 单测（`app/src/test/.../Migration_22_23Test.kt`）只能断言「SQL 语句形状对」；
 * 这里验证「在真实 SQLite 上按序执行成功，且结果符合 Room schema 校验 + 数据语义正确」：
 *
 * 1. `helper.runMigrationsAndValidate(TEST_DB, 23, true, MIGRATION_22_23)` —— 迁移跑通，
 *    且迁移后的实际表结构与导出的 23.json 完全一致
 *    （列 / 索引 / 外键任一不符即抛异常，**与线上闪退的栈完全一致**）
 * 2. `course_records` 表存在，八列齐全，**没有任何一列带 DEFAULT**
 * 3. 两条索引都在（`index_course_records_courseId` / `..._courseId_recordedAt`）
 * 4. **外键生效**：删课连带删成绩记录（需 `PRAGMA foreign_keys = ON`）
 * 5. **老数据搬迁**：有 gradePoint 且有学分的课 → 生成一条 INITIAL 记录；
 *    没有学分的课 → 不生成记录
 * 6. 绩点反查是近似值但**能原样还原**（迁移前后 GPA 不变）
 *
 * ## 运行前提
 *
 * 需要连接的设备或模拟器（`adb devices` 非空）。
 * 跑法：
 * ```
 * ./gradlew -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.core.database.Migration_22_23Test connectedDebugAndroidTest
 * ```
 *
 * ## 为什么测试名不用反引号空格写法
 *
 * DEX 035（minSdk 26 对应的版本）不允许方法名含空格，会直接 `dexBuilderDebugAndroidTest FAILED`。
 * 所以仪表测试一律用 camelCase 方法名 + 注释描述意图。
 */
@RunWith(AndroidJUnit4::class)
class Migration_22_23Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    /**
     * 22→23：表建出来了 + 老成绩搬成了 INITIAL 记录 + 删课连带删记录。
     */
    @Test
    fun migrate22To23CreatesCourseRecordsAndBackfillsLegacyGrades() {
        // ===== 1. 造一份 v22 结构的库，塞入存量课程 =====
        val db22 = helper.createDatabase(TEST_DB, 22)
        db22.apply {
            // 一个学期（courses.semester → semesters.name）
            execSQL(
                "INSERT INTO semesters (id, name, startDate, endDate, isCurrent, createdAt) " +
                    "VALUES (1, '2025-2026-1', 1000, 2000, 1, 1000)",
            )
            // 课 1：有绩点 + 有学分 → 应搬出一条 INITIAL 记录（4.0 绩点 → 90 分）
            execSQL(
                "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                    "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                    "VALUES (1, '高等数学 A', '李老师', '教三 201', 1, 480, 525, 4280391411, " +
                    "'2025-2026-1', '1-16', 15, NULL, 4.0, 4.0, 1000, 1000)",
            )
            // 课 2：有绩点 + 有学分 → 应搬出一条 INITIAL 记录（3.0 绩点 → 80 分）
            execSQL(
                "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                    "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                    "VALUES (2, '体育', '王老师', '操场', 3, 810, 855, 4280391411, " +
                    "'2025-2026-1', NULL, 15, NULL, 1.0, 3.0, 2000, 2000)",
            )
            // 课 3：有绩点但**没有学分** → 不应生成记录
            execSQL(
                "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                    "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                    "VALUES (3, '讲座', '钱老师', '报告厅', 5, 600, 645, 4280391411, " +
                    "NULL, NULL, 15, NULL, NULL, 3.0, 3000, 3000)",
            )
            // 课 4：**没有绩点** → 不应生成记录
            execSQL(
                "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                    "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                    "VALUES (4, '还没出分', '孙老师', '实验楼', 2, 700, 745, 4280391411, " +
                    "'2025-2026-1', NULL, 15, NULL, 3.0, NULL, 4000, 4000)",
            )
        }
        db22.close()

        // ===== 2. 跑迁移并向 Room 校验 schema（结构性错误在这里就会炸）=====
        val db23 = helper.runMigrationsAndValidate(TEST_DB, 23, true, MIGRATION_22_23)

        // ===== 3. 表存在、八列齐全、且没有任何一列带 DEFAULT =====
        db23.query("PRAGMA table_info(`course_records`)").use { c ->
            val columns = mutableMapOf<String, Pair<Int, String?>>() // name -> (notNull, dflt_value)
            while (c.moveToNext()) {
                columns[c.getString(1)] = c.getInt(3) to c.getString(4)
            }
            assertEquals(
                "course_records 必须有八列",
                listOf(
                    "courseId", "credit", "id", "note", "recordedAt", "score", "semester", "type",
                ),
                columns.keys.sorted(),
            )
            assertEquals("id 必须是 NOT NULL", 1, columns.getValue("id").first)
            assertEquals("courseId 必须是 NOT NULL", 1, columns.getValue("courseId").first)
            assertEquals("semester 必须是 NOT NULL", 1, columns.getValue("semester").first)
            assertEquals("score 必须是 NOT NULL", 1, columns.getValue("score").first)
            assertEquals("credit 必须是 NOT NULL", 1, columns.getValue("credit").first)
            assertEquals("type 必须是 NOT NULL", 1, columns.getValue("type").first)
            assertEquals("recordedAt 必须是 NOT NULL", 1, columns.getValue("recordedAt").first)
            assertEquals("note 必须可空", 0, columns.getValue("note").first)
            // Room 拿 PRAGMA 的 dflt_value 与实体的 defaultValue 比对 —— 两侧都必须没有
            // columns 的值是 Pair(notNull, dflt_value) ——
            // 解构出来的第二个分量是**整个 Pair**，不是 dflt_value 本身。
            // 跟 null 比当然不等：那是断言写错了，不是 schema 有问题。
            columns.forEach { (name, notNullAndDefault) ->
                assertEquals("列 $name 不得带 DEFAULT", null, notNullAndDefault.second)
            }
        }

        // ===== 4. 两条索引都在 =====
        db23.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'course_records'",
        ).use { c ->
            val indexNames = mutableSetOf<String>()
            while (c.moveToNext()) indexNames += c.getString(0)
            assertTrue(
                "必须有 index_course_records_courseId，实际：$indexNames",
                indexNames.contains("index_course_records_courseId"),
            )
            assertTrue(
                "必须有 index_course_records_courseId_recordedAt，实际：$indexNames",
                indexNames.contains("index_course_records_courseId_recordedAt"),
            )
        }

        // ===== 5. 老数据搬迁：只有「有绩点 + 有学分」的两门课被搬 =====
        db23.query(
            "SELECT courseId, semester, score, credit, type, recordedAt FROM course_records " +
                "ORDER BY courseId",
        ).use { c ->
            assertTrue("应只有两条记录", c.moveToFirst())

            // 课 1：4.0 绩点 → 反查 90 分
            assertEquals(1L, c.getLong(0))
            assertEquals("2025-2026-1", c.getString(1))
            assertEquals(90.0, c.getDouble(2), 0.0001)
            assertEquals(4.0, c.getDouble(3), 0.0001)
            assertEquals("INITIAL", c.getString(4))
            assertEquals(1000L, c.getLong(5))

            // 课 2：3.0 绩点 → 反查 80 分
            assertTrue(c.moveToNext())
            assertEquals(2L, c.getLong(0))
            assertEquals(80.0, c.getDouble(2), 0.0001)
            assertEquals(1.0, c.getDouble(3), 0.0001)

            // 课 3（没学分）与课 4（没绩点）都不该出现
            assertTrue("不该多出记录（没学分的课 / 没绩点的课都不搬）", !c.moveToNext())
        }

        // ===== 6. 迁出的记录带近似值说明 =====
        db23.query("SELECT note FROM course_records WHERE courseId = 1").use { c ->
            assertTrue(c.moveToFirst())
            val note = c.getString(0)
            assertTrue("备注必须说明分数是近似值", note != null && note.contains("近似值"))
        }

        // ===== 7. 外键生效：删课连带删成绩记录 =====
        //
        // ⚠️ 必须先显式开启外键强制：Android 的 SQLiteDatabase **默认不开** foreign_keys，
        // MigrationTestHelper 返回的是裸连接，不像 Room 的 RoomOpenHelper 会自己开。
        // 另：PRAGMA foreign_keys 在事务内是 no-op，必须放在迁移事务已提交之后的现在。
        db23.execSQL("PRAGMA foreign_keys = ON")
        assertEquals(
            "外键强制应已开启（否则下面两条断言会失真）",
            1,
            foreignKeysEnabled(db23),
        )
        db23.execSQL("DELETE FROM courses WHERE id = 1")
        db23.query("SELECT COUNT(*) FROM course_records WHERE courseId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("删课必须连带删掉成绩记录", 0, c.getInt(0))
        }
        // 别的课的成绩不受影响
        db23.query("SELECT COUNT(*) FROM course_records WHERE courseId = 2").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("别的课的成绩不该被删", 1, c.getInt(0))
        }

        db23.close()
    }

    /** 22→23：空库（一条课程都没有）也能安全迁移 */
    @Test
    fun migrate22To23IsSafeForFreshV22DatabaseWithoutAnyCourse() {
        // MigrationTestHelper 用 22.json 重建库，**不会**调用 RoomDatabase.Callback.seed。
        // 所以 v22 库是空的 —— 迁移必须不抛异常，且成绩记录表照样建出来。
        val db22 = helper.createDatabase(TEST_DB, 22)
        db22.close()

        val db23 = helper.runMigrationsAndValidate(TEST_DB, 23, true, MIGRATION_22_23)
        assertEquals(0, countRows(db23, "courses"))
        assertEquals(0, countRows(db23, "course_records"))
        db23.close()
    }

    /** 22→23：课表没有学期（semester 为 null）时成绩记录填占位学期名 */
    @Test
    fun migrate22To23UsesPlaceholderSemesterWhenCourseHasNoSemester() {
        val db22 = helper.createDatabase(TEST_DB, 22)
        db22.execSQL(
            "INSERT INTO courses (id, name, teacher, location, dayOfWeek, startTime, endTime, " +
                "color, semester, weeks, reminderMinutes, note, credit, gradePoint, createdAt, updatedAt) " +
                "VALUES (1, '没归学期的课', '周老师', '教学楼', 1, 480, 525, 4280391411, " +
                "NULL, NULL, 15, NULL, 2.0, 4.0, 1000, 1000)",
        )
        db22.close()

        val db23 = helper.runMigrationsAndValidate(TEST_DB, 23, true, MIGRATION_22_23)
        db23.query("SELECT semester FROM course_records WHERE courseId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(
                "没归学期的课应填占位学期名",
                CourseRecordDefaults.UNKNOWN_SEMESTER,
                c.getString(0),
            )
        }
        db23.close()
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

    private companion object {
        const val TEST_DB = "migration-22-23-test"
    }
}
