package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 21 → 22：课表「周次下沉到课时」（Phase 29）
 *
 * ## 目标
 *
 * 给 `course_sessions` 加一列 —— `weeks`：
 * 同一门课的不同上课时段，可能不是每周都上
 * （比如「高数」每周一 1-2 节连上 16 周，但「实验课」只在单周上）。
 * 周次挂在课程上就不够用了。
 *
 * 1. `ALTER TABLE course_sessions ADD COLUMN weeks TEXT`
 *
 * ## 为什么这一列是**可空**，而且**不需要回填**
 *
 * 这是本次迁移最关键的一点：
 *
 * - **可空**：`weeks = NULL` 的语义是「**沿用课程级的周次**」——
 *   跟 [com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity] 里
 *   `teacher` / `location` 的「空串 = 沿用课程级」是同一个心智模型。
 * - **不需要回填**：存量课时的 `weeks` 全是 NULL → 全部沿用课程级 → 渲染结果与迁移前**逐字节一致**。
 *
 * 如果当初把这一列做成 `NOT NULL DEFAULT ''`，就得多跑一条 UPDATE 把课程级的值抄下来 ——
 * 抄完之后每个课时都「看起来有自己的周次」，用户改课程级周次时它们又不跟着变，
 * 正是 [com.example.personalassistant.core.database.Migration_20_21] 里教师 / 地点踩过的那类坑。
 * 可空 + 不回填，从根上绕开了它。
 *
 * ## ⚠️ ALTER TABLE 这一列**不带 DEFAULT**
 *
 * 可空列允许没有 DEFAULT（默认值就是 NULL）：
 *
 * - **SQLite 层面**：`ADD COLUMN x TEXT` 合法，等价于「已有行这一列为 NULL」。
 * - **Room schema 校验层面**：Room 只对 **NOT NULL** 列要求 `defaultValue` 与迁移语句**逐字一致**；
 *   可空列两侧都不写 defaultValue，天然一致。
 *
 * ⚠️ 如果后来把这个字段改成 NOT NULL，实体侧必须同步写
 * `@ColumnInfo(defaultValue = "...")`，且与这里的 `DEFAULT ...` **逐字一致** ——
 * 否则运行期直接抛 `Migration didn't properly handle: course_sessions`。
 *
 * ## 幂等
 *
 * `ALTER TABLE ADD COLUMN` 在 SQLite 里没有 `IF NOT EXISTS` 语法 ——
 * 迁移本来就只跑一次，不重复执行。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration21To22Statements().forEach { database.execSQL(it) }
    }
}

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_20_21] 的做法）。
 */
internal fun migration21To22Statements(): List<String> = listOf(
    // 课时的周次规则（NULL = 沿用课程级，不回填）
    "ALTER TABLE `course_sessions` ADD COLUMN `weeks` TEXT",
)
