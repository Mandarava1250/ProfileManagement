package com.example.personalassistant.core.database

import com.example.personalassistant.feature.task.domain.model.TaskPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Migration_30_31Test {
    @Test
    fun `迁移注册到应用数据库`() {
        assertEquals(35, APP_DATABASE_VERSION)
        assertTrue(AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_30_31 })
    }

    @Test
    fun `默认值形状与实体一致`() {
        val statements = migration30To31Statements()
        assertEquals(6, statements.size)
        assertTrue(statements[0].contains("repeatInterval INTEGER NOT NULL DEFAULT 1"))
        assertTrue(statements[3].contains("repeatGeneratedCount INTEGER NOT NULL DEFAULT 0"))
        assertTrue(statements[5].contains("repeatType = 'weekly'"))
    }

    @Test
    fun `旧优先级按已确认顺序迁移`() {
        assertEquals(TaskPriority.NONE, TaskPriority.fromLegacyDb(0))
        assertEquals(TaskPriority.NOT_URGENT_NOT_IMPORTANT, TaskPriority.fromLegacyDb(3))
        assertEquals(TaskPriority.URGENT_NOT_IMPORTANT, TaskPriority.fromLegacyDb(1))
        assertEquals(TaskPriority.NOT_URGENT_IMPORTANT, TaskPriority.fromLegacyDb(2))
        assertEquals(TaskPriority.URGENT_IMPORTANT, TaskPriority.fromLegacyDb(4))
    }
}
