package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_36_37Test {
    @Test
    fun `migration seeds default task lists and is registered`() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_36_37 })
        val statements = migration36To37Statements()
        assertEquals(3, statements.size)
        listOf("学习", "生活", "工作").forEach { name ->
            assertTrue(statements.any { it.contains("'$name'") })
        }
    }
}
