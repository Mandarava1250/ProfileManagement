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
class Migration_31_32Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migratesAndKeepsCustomEndTitle(): Unit {
        helper.createDatabase(DB_NAME, 31).apply {
            execSQL(
                "INSERT INTO task_lists (id,nameNormalized,displayName,colorHex,iconKey,sortOrder,isSystem,isArchived,createdAt) " +
                    "VALUES (1,'inbox','收集箱',4294901760,'',0,1,0,0)",
            )
            execSQL(
                "INSERT INTO tasks (title, priority, isCompleted, createdAt, updatedAt, holidayStrategy, startAt, endAt) " +
                    "VALUES ('旧时段', 1, 0, 100, 100, 0, 1000, 2000)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB_NAME, 32, true, MIGRATION_31_32)
        db.query("SELECT hasCustomEndTime FROM tasks").use { c ->
            c.moveToFirst()
            assertEquals(1, c.getInt(0))
        }
        db.close()
    }

    private companion object { const val DB_NAME = "migration_31_32_test" }
}
