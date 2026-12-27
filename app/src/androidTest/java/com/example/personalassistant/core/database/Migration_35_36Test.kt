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
class Migration_35_36Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun preservesHabitAndAppliesDefaultScheduleFields(): Unit {
        helper.createDatabase(DB_NAME, 35).apply {
            execSQL(
                "INSERT INTO habits (id,name,iconKey,color,targetType,targetCount,unit,sortOrder,isArchived,createdAt) " +
                    "VALUES (1,'喝水','star',4294901760,'DAILY',8,'杯',0,0,100)"
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB_NAME, 36, true, MIGRATION_35_36)
        db.query(
            "SELECT name,targetCount,scheduleDays,intervalDays,startDate,durationDays,groupName,reminders,autoOpenLog FROM habits"
        ).use { c ->
            c.moveToFirst()
            assertEquals("喝水", c.getString(0))
            assertEquals(8, c.getInt(1))
            assertEquals(0, c.getInt(2))
            assertEquals(1, c.getInt(3))
            assertNull(c.getString(4))
            assertNull(c.getString(5))
            assertNull(c.getString(6))
            assertNull(c.getString(7))
            assertEquals(0, c.getInt(8))
        }
        db.close()
    }

    private companion object { const val DB_NAME = "migration_35_36_test" }
}
