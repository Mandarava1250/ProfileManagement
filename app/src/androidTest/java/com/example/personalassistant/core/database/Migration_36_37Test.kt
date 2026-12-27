package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Migration_36_37Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun addsDefaultListsWithoutDroppingExistingOnes(): Unit {
        helper.createDatabase(DB_NAME, 36).apply {
            execSQL(
                "INSERT INTO task_lists (id,nameNormalized,displayName,colorHex,iconKey,sortOrder,isSystem,isArchived,createdAt) " +
                    "VALUES (1,'inbox','收集箱',4294931508,'',0,1,0,0)"
            )
            execSQL(
                "INSERT INTO task_lists (id,nameNormalized,displayName,colorHex,iconKey,sortOrder,isSystem,isArchived,createdAt) " +
                    "VALUES (2,'旅游','旅游',4294931508,'',4,0,0,0)"
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB_NAME, 37, true, MIGRATION_36_37)
        db.query("SELECT displayName FROM task_lists ORDER BY sortOrder").use { c ->
            val names = buildList {
                while (c.moveToNext()) add(c.getString(0))
            }
            assertTrue(names.containsAll(listOf("收集箱", "学习", "生活", "工作", "旅游")))
        }
        db.close()
    }

    private companion object { const val DB_NAME = "migration_36_37_test" }
}
