package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v37 → v38：任务增加附件元数据列；存量任务默认没有附件。 */
val MIGRATION_37_38 = object : Migration(37, 38) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration37To38Statements().forEach(database::execSQL)
    }
}

internal fun migration37To38Statements(): List<String> = listOf(
    "ALTER TABLE tasks ADD COLUMN attachmentsJson TEXT",
)
