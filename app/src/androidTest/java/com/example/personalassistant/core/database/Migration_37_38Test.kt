package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration_37_38Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun preservesTasksAndAddsEmptyAttachments(): Unit {
        helper.createDatabase(DB_NAME, 37).apply {
            execSQL(
                "INSERT INTO task_lists (id,nameNormalized,displayName,colorHex,iconKey,sortOrder,isSystem,isArchived,createdAt) " +
                    "VALUES (1,'inbox','收集箱',4294931508,'',0,1,0,0)"
            )
            execSQL(
                "INSERT INTO tasks (title,priority,isCompleted,createdAt,updatedAt,holidayStrategy,listId) " +
                    "VALUES ('旧任务',1,0,100,100,'SKIP',1)"
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB_NAME, 38, true, MIGRATION_37_38)
        db.query("SELECT title,attachmentsJson FROM tasks").use { c ->
            c.moveToFirst()
            assertEquals("旧任务", c.getString(0))
            assertNull(c.getString(1))
        }
        db.close()
    }

    private companion object { const val DB_NAME = "migration_37_38_test" }
}
