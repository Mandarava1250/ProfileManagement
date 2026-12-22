package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v33 → v34：提醒支持以结束时间为基准，以及完成后停止的持续提醒。 */
val MIGRATION_33_34 = object : Migration(33, 34) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration33To34Statements().forEach(database::execSQL)
    }
}

internal fun migration33To34Statements(): List<String> = listOf(
    "ALTER TABLE tasks ADD COLUMN reminderAtEnd INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE tasks ADD COLUMN persistentReminder INTEGER NOT NULL DEFAULT 0",
)
