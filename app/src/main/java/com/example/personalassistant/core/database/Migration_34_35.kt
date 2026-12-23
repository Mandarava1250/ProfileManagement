package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v34 → v35：同一任务可保存多条提醒；旧列保留作兼容回落。 */
val MIGRATION_34_35 = object : Migration(34, 35) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration34To35Statements().forEach(database::execSQL)
    }
}

internal fun migration34To35Statements(): List<String> = listOf(
    "ALTER TABLE tasks ADD COLUMN reminderRulesJson TEXT",
)
