package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_32_33Test {
    @Test
    fun `migration registers reminder offset column`() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_32_33 })
        assertEquals(listOf("ALTER TABLE tasks ADD COLUMN reminderOffsetMinutes INTEGER"), migration32To33Statements())
    }
}
