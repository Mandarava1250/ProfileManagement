package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v36 → v37：补充默认用户清单 学习 / 生活 / 工作；表结构不变。 */
val MIGRATION_36_37 = object : Migration(36, 37) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration36To37Statements().forEach(database::execSQL)
    }
}

internal fun migration36To37Statements(): List<String> = seedDefaultTaskListsSql()
