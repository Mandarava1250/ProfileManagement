package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_37_38Test {

    @Test
    fun addsAttachmentColumnAndIsRegistered() {
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_37_38 })
        assertEquals(
            listOf("ALTER TABLE tasks ADD COLUMN attachmentsJson TEXT"),
            migration37To38Statements(),
        )
    }
}
