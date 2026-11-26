package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 26 → 27：重复事件的排除日表（Phase 31 3.2）
 *
 * ## 目标
 *
 * 新建 `event_exdates` —— 某个重复事件在哪些天「不发生」（RFC 5545 的 EXDATE）。
 *
 * ## ⚠️ 新表形状必须与 Room 生成的 DDL 逐字一致
 *
 * Room 在编译期生成 `27.json`（schema 快照），运行期靠 `TableInfo` 比对
 * 「迁移出来的表」与「Entity 声明的表」—— 不一致就抛
 * `Migration didn't properly handle: event_exdates`。
 *
 * 要点：
 * - `id` 用 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`（对应 `autoGenerate = true`）
 * - Long → `INTEGER NOT NULL`
 * - 外键 `eventId` → `events.id`（ON UPDATE NO ACTION / ON DELETE CASCADE）
 *   - **CASCADE**：删事件连带删掉排除日，不留孤儿行
 * - 唯一索引 `(eventId, exDate)`：同一个事件的同一天只能排除一次
 *   - 索引名用 Room 的命名规则 `index_event_exdates_eventId_exDate`
 * - ⚠️ 本表**没有可空列**，所以不涉及「DEFAULT 写法」那套坑
 *
 * ## 幂等
 *
 * 建表 / 建索引用 `CREATE ... IF NOT EXISTS`；迁移在 SQLite 里只跑一次。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_26_27 = object : Migration(26, 27) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration26To27Statements().forEach { database.execSQL(it) }
    }
}

/** 事件排除日表名 */
internal const val EVENT_EXDATES_TABLE = "event_exdates"

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_25_26] 的做法）。
 */
internal fun migration26To27Statements(): List<String> = buildList {
    add(createEventExDatesTableSql())
    add(createEventExDatesEventIdExDateIndexSql())
}

/**
 * v27 的 `event_exdates` 目标表结构（**必须与 Room 生成的形状逐字一致**）。
 */
internal fun createEventExDatesTableSql(): String = """
    CREATE TABLE IF NOT EXISTS `$EVENT_EXDATES_TABLE` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `eventId` INTEGER NOT NULL,
        `exDate` INTEGER NOT NULL,
        FOREIGN KEY(`eventId`) REFERENCES `events`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    )
""".trimIndent()

/** 复合唯一索引：`(eventId, exDate)` —— 同一事件的同一天只能排除一次 */
internal fun createEventExDatesEventIdExDateIndexSql(): String =
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_event_exdates_eventId_exDate` " +
        "ON `$EVENT_EXDATES_TABLE` (`eventId`, `exDate`)"
