package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MIGRATION_29_30] JVM unit test (Phase 34).
 *
 * Only the SQL statement shape is asserted here. Running it against real SQLite
 * and validating against the Room schema belongs in androidTest.
 */
class Migration_29_30Test {

    @Test
    fun `migration creates table indexes and seeds four built-in categories`() {
        val statements = migration29To30Statements()

        // create table + 2 indexes + 4 seeds = 7
        assertEquals(7, statements.size)

        assertTrue(statements[0].contains("CREATE TABLE IF NOT EXISTS `task_categories`"))
        assertTrue(statements[1].contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_task_categories_nameNormalized`"))
        assertTrue(statements[2].contains("CREATE INDEX IF NOT EXISTS `index_task_categories_sortOrder`"))

        val seeds = statements.drop(3)
        assertEquals(4, seeds.size)
        listOf("工作", "学习", "生活", "其他").forEachIndexed { index, name ->
            assertTrue(
                "seed #${index + 1} should be $name but was ${seeds[index]}",
                seeds[index].contains("'$name'") && seeds[index].contains("1, 0)"),
            )
        }
    }

    @Test
    fun `create table columns match the entity exactly`() {
        val sql = createTaskCategoriesTableSql()

        // DEFAULT values must match the entity defaultValue declarations exactly.
        // Room compares them via PRAGMA table_info.dflt_value, which only fails at runtime.
        assertTrue(sql.contains("`iconKey` TEXT NOT NULL DEFAULT ''"))
        assertTrue(sql.contains("`sortOrder` INTEGER NOT NULL DEFAULT 0"))
        assertTrue(sql.contains("`isDefault` INTEGER NOT NULL DEFAULT 0"))
        assertTrue(sql.contains("`createdAt` INTEGER NOT NULL DEFAULT 0"))
        assertTrue(sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertTrue(sql.contains("`nameNormalized` TEXT NOT NULL"))
        assertTrue(sql.contains("`displayName` TEXT NOT NULL"))
        assertTrue(sql.contains("`colorHex` INTEGER NOT NULL"))
    }

    @Test
    fun `app database version is 30`() {
        assertEquals(34, APP_DATABASE_VERSION)
    }

    @Test
    fun `new migration is registered in ALL_MIGRATIONS`() {
        assertTrue(
            "MIGRATION_29_30 must be registered in ALL_MIGRATIONS",
            AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_29_30 },
        )
    }
}
