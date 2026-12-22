package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_33_34Test {
    @Test
    fun `migration registers reminder anchor and persistent columns`() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_33_34 })
        assertEquals(
            listOf(
                "ALTER TABLE tasks ADD COLUMN reminderAtEnd INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE tasks ADD COLUMN persistentReminder INTEGER NOT NULL DEFAULT 0",
            ),
            migration33To34Statements(),
        )
    }
}
