package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v30 → v31：优先级改为紧急 / 重要组合，并补全自定义重复规则的持久化字段。 */
val MIGRATION_30_31 = object : Migration(30, 31) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration30To31Statements().forEach(database::execSQL)
    }
}

internal fun migration30To31Statements(): List<String> = listOf(
    "ALTER TABLE tasks ADD COLUMN repeatInterval INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE tasks ADD COLUMN repeatAnchorDate TEXT",
    "ALTER TABLE tasks ADD COLUMN repeatRemainingCount INTEGER",
    "ALTER TABLE tasks ADD COLUMN repeatGeneratedCount INTEGER NOT NULL DEFAULT 0",
    "UPDATE tasks SET priority = CASE priority WHEN 0 THEN 1 WHEN 3 THEN 0 WHEN 1 THEN 3 WHEN 2 THEN 2 WHEN 4 THEN 4 ELSE 1 END",
    "UPDATE tasks SET repeatType = 'weekly' WHERE repeatDays IS NOT NULL AND repeatDays <> '' AND repeatType <> 'weekly'",
)
