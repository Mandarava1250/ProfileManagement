package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_31_32Test {
    @Test
    fun `migration is registered and has expected default`() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_31_32 })
        assertEquals(2, migration31To32Statements().size)
        assertTrue(migration31To32Statements()[0].contains("hasCustomEndTime INTEGER NOT NULL DEFAULT 0"))
    }
}
