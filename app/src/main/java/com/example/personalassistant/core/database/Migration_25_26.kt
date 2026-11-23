package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 25 → 26：调课 / 请假 + 课程关联日历事件（Phase 30 P6 课表三件）
 *
 * ## 目标
 *
 * 1. 新建 `course_session_exceptions` —— 某门课在某一天的临时安排（停课 / 改期）
 * 2. `events` 加两列 `linkedCourseId` / `linkedCourseDate` —— 「课程 → 日历事件」的幂等键
 *
 * ## ⚠️ 新表形状必须与 Room 生成的 DDL 逐字一致
 *
 * Room 在编译期生成 `26.json`（schema 快照），运行期靠 `TableInfo` 比对
 * 「迁移出来的表」与「Entity 声明的表」—— 不一致就抛
 * `Migration didn't properly handle: course_session_exceptions`。
 *
 * 要点：
 * - `id` 用 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`（对应 `autoGenerate = true`）
 * - Long → `INTEGER NOT NULL`；Int → `INTEGER NOT NULL`；String → `TEXT`
 * - ⚠️ **可空列一律不写 DEFAULT** —— SQLite 的 `dflt_value` 必须是 NULL，
 *   写 `DEFAULT NULL` 反而会让 Room 判 schema 不匹配（见 `TransactionEntity.transferAccountId`
 *   的注释：声明 `defaultValue = "NULL"` 会把字符串 "NULL" 写进 schema JSON 比对，直接红）
 * - 索引名用 Room 的命名规则 `index_course_session_exceptions_<cols>`
 *
 * ## ⚠️ 外键只有**一条**，而且刻意**不**指向 `course_sessions`
 *
 * `courseId → courses.id`（CASCADE / NO ACTION）。
 *
 * 不外键 `course_sessions.id` 的理由：`upsertCourseWithSessions` 是「全删再全插」，
 * 每次保存课程都会重写课时的 id —— 外键过去必成孤儿，而且是**静默**的孤儿。
 *
 * ## ⚠️ events 的两列用 `ADD COLUMN`，**不带 DEFAULT**
 *
 * 可空的新列用 `ALTER TABLE ... ADD COLUMN x INTEGER`（不带 DEFAULT 子句）。
 * 存量行该列自然是 NULL —— 「不是从课程生成的」正好是默认值，语义也对。
 *
 * ## 幂等
 *
 * 建表 / 建索引用 `CREATE ... IF NOT EXISTS`；迁移在 SQLite 里只跑一次。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration25To26Statements().forEach { database.execSQL(it) }
    }
}

/** 课时例外表名 */
internal const val COURSE_SESSION_EXCEPTIONS_TABLE = "course_session_exceptions"

/** 日历事件表名 */
internal const val EVENTS_TABLE = "events"

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_24_25] 的做法）。
 */
internal fun migration25To26Statements(): List<String> = buildList {
    add(createCourseSessionExceptionsTableSql())
    add(createCourseSessionExceptionsCourseIdIndexSql())
    add(createCourseSessionExceptionsCourseIdDateIndexSql())
    add(addEventLinkedCourseIdColumnSql())
    add(addEventLinkedCourseDateColumnSql())
    add(createEventLinkedCourseIndexSql())
}

/**
 * v26 的 `course_session_exceptions` 目标表结构（**必须与 Room 生成的形状逐字一致**）。
 *
 * ⚠️ 可空列（`movedToDate` / `movedStartTime` / `movedEndTime` / `note`）**不要**加 DEFAULT。
 */
internal fun createCourseSessionExceptionsTableSql(): String = """
    CREATE TABLE IF NOT EXISTS `$COURSE_SESSION_EXCEPTIONS_TABLE` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `courseId` INTEGER NOT NULL,
        `date` INTEGER NOT NULL,
        `type` INTEGER NOT NULL,
        `movedToDate` INTEGER,
        `movedStartTime` INTEGER,
        `movedEndTime` INTEGER,
        `note` TEXT,
        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    )
""".trimIndent()

/** 单列索引：`courseId` —— 「某门课的全部例外」走它 */
internal fun createCourseSessionExceptionsCourseIdIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_course_session_exceptions_courseId` " +
        "ON `$COURSE_SESSION_EXCEPTIONS_TABLE` (`courseId`)"

/** 复合唯一索引：`(courseId, date)` —— 一门课一天最多一条例外 */
internal fun createCourseSessionExceptionsCourseIdDateIndexSql(): String =
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_course_session_exceptions_courseId_date` " +
        "ON `$COURSE_SESSION_EXCEPTIONS_TABLE` (`courseId`, `date`)"

/**
 * `events` 加 `linkedCourseId` 列 —— 「这个事件来自哪门课」
 *
 * ⚠️ **不带 DEFAULT**：可空新列用 `ADD COLUMN` 不带 DEFAULT 子句，
 * 存量行自然是 NULL（= 不是从课程生成的），语义正好。
 */
internal fun addEventLinkedCourseIdColumnSql(): String =
    "ALTER TABLE `$EVENTS_TABLE` ADD COLUMN `linkedCourseId` INTEGER"

/** `events` 加 `linkedCourseDate` 列 —— 「这个事件对应课程的哪一天」（幂等键的一半） */
internal fun addEventLinkedCourseDateColumnSql(): String =
    "ALTER TABLE `$EVENTS_TABLE` ADD COLUMN `linkedCourseDate` INTEGER"

/**
 * `events` 的复合索引：`(linkedCourseId, linkedCourseDate)` —— 幂等查重走它
 *
 * 索引名用 Room 的命名规则 `index_events_<cols>`。
 */
internal fun createEventLinkedCourseIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_events_linkedCourseId_linkedCourseDate` " +
        "ON `$EVENTS_TABLE` (`linkedCourseId`, `linkedCourseDate`)"
