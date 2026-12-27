package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_35_36Test {
    @Test
    fun `migration adds habit schedule fields with compatible defaults`() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_35_36 })
        val statements = migration35To36Statements()
        assertEquals(8, statements.size)
        assertTrue(statements.any { it == "ALTER TABLE habits ADD COLUMN scheduleDays INTEGER NOT NULL DEFAULT 0" })
        assertTrue(statements.any { it == "ALTER TABLE habits ADD COLUMN intervalDays INTEGER NOT NULL DEFAULT 1" })
        assertTrue(statements.any { it == "ALTER TABLE habits ADD COLUMN autoOpenLog INTEGER NOT NULL DEFAULT 0" })
        assertTrue(statements.any { it == "ALTER TABLE habits ADD COLUMN reminders TEXT" })
    }
}
