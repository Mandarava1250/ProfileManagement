package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v31 → v32：记录结束时间是否被用户单独设置，支持跟随开始时间。 */
val MIGRATION_31_32 = object : Migration(31, 32) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration31To32Statements().forEach(database::execSQL)
    }
}

internal fun migration31To32Statements(): List<String> = listOf(
    "ALTER TABLE tasks ADD COLUMN hasCustomEndTime INTEGER NOT NULL DEFAULT 0",
    "UPDATE tasks SET hasCustomEndTime = 1 WHERE endAt IS NOT NULL AND endAt <> startAt",
)
