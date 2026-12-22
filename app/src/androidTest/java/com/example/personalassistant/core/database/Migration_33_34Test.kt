package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration_33_34Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migratesAndDefaultsNewReminderColumns(): Unit {
        helper.createDatabase(DB_NAME, 33).apply {
            execSQL(
                "INSERT INTO task_lists (id,nameNormalized,displayName,colorHex,iconKey,sortOrder,isSystem,isArchived,createdAt) " +
                    "VALUES (1,'inbox','收集箱',4294901760,'',0,1,0,0)",
            )
            execSQL(
                "INSERT INTO tasks (title, priority, isCompleted, reminderTime, createdAt, updatedAt, holidayStrategy) " +
                    "VALUES ('旧提醒', 1, 0, 5000, 100, 100, 0)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB_NAME, 34, true, MIGRATION_33_34)
        db.query("SELECT title, reminderTime, reminderAtEnd, persistentReminder FROM tasks").use { c ->
            c.moveToFirst()
            assertEquals("旧提醒", c.getString(0))
            assertEquals(5000L, c.getLong(1))
            assertEquals(0, c.getInt(2))
            assertEquals(0, c.getInt(3))
        }
        db.close()
    }

    private companion object { const val DB_NAME = "migration_33_34_test" }
}
