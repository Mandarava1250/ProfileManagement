package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v32 → v33：提醒支持相对任务时间提前 N 分钟。 */
val MIGRATION_32_33 = object : Migration(32, 33) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration32To33Statements().forEach(database::execSQL)
    }
}

internal fun migration32To33Statements(): List<String> = listOf(
    "ALTER TABLE tasks ADD COLUMN reminderOffsetMinutes INTEGER",
)
