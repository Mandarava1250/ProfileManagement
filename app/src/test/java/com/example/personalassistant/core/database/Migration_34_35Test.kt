package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_34_35Test {
    @Test
    fun `migration adds nullable multi reminder column and is registered`() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_34_35 })
        assertEquals(
            listOf("ALTER TABLE tasks ADD COLUMN reminderRulesJson TEXT"),
            migration34To35Statements(),
        )
    }
}
