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
class Migration_30_31Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migratesAndPreservesTaskData(): Unit {
        helper.createDatabase(DB_NAME, 30).apply {
            execSQL(
                "INSERT INTO task_lists (id,nameNormalized,displayName,colorHex,iconKey,sortOrder,isSystem,isArchived,createdAt) " +
                    "VALUES (1,'inbox','收集箱',4294901760,'',0,1,0,0)",
            )
            execSQL(
                "INSERT INTO tasks (title, priority, isCompleted, createdAt, updatedAt, holidayStrategy, repeatType) " +
                    "VALUES ('迁移测试', 1, 0, 100, 100, 0, 'weekly')",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB_NAME, 32, true, MIGRATION_30_31, MIGRATION_31_32)
        db.query("SELECT title, priority, repeatType, repeatInterval, repeatGeneratedCount FROM tasks").use { c ->
            c.moveToFirst()
            assertEquals("迁移测试", c.getString(0))
            assertEquals(3, c.getInt(1))
            assertEquals("weekly", c.getString(2))
            assertEquals(1, c.getInt(3))
            assertEquals(0, c.getInt(4))
        }
        db.close()
    }

    private companion object { const val DB_NAME = "migration_30_31_test" }
}
