package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v35 → v36：habit 编辑页新增字段；旧行用默认值保持原有每日/每周行为。 */
val MIGRATION_35_36 = object : Migration(35, 36) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration35To36Statements().forEach(database::execSQL)
    }
}

internal fun migration35To36Statements(): List<String> = listOf(
    "ALTER TABLE habits ADD COLUMN encouragement TEXT",
    "ALTER TABLE habits ADD COLUMN scheduleDays INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE habits ADD COLUMN intervalDays INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE habits ADD COLUMN startDate INTEGER",
    "ALTER TABLE habits ADD COLUMN durationDays INTEGER",
    "ALTER TABLE habits ADD COLUMN groupName TEXT",
    "ALTER TABLE habits ADD COLUMN reminders TEXT",
    "ALTER TABLE habits ADD COLUMN autoOpenLog INTEGER NOT NULL DEFAULT 0",
)
