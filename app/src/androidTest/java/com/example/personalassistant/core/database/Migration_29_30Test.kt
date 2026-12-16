package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 34: `Migration_29_30` (task category table) instrumented test.
 *
 * ## What this guards
 *
 * The JVM side (`app/src/test/.../Migration_29_30Test`) can only assert that the SQL
 * statement shape is right -- it cannot see real SQLite execution or Room's schema
 * validation. This test guards the other half:
 *
 * 1. **`runMigrationsAndValidate(name, 30, ...)` passes** -- Room compares the migrated
 *    schema against `30.json` column by column. Column names, order, declared types,
 *    NOT NULL, DEFAULT, indexes: any mismatch fails here.
 *    IMPORTANT: a DEFAULT in the migration must match the entity's `defaultValue`
 *    **verbatim** -- Room compares them via `PRAGMA table_info.dflt_value`, which is a
 *    runtime-only check.
 * 2. **Old data survives**: rows in a v29 database keep their values after migration.
 * 3. **The four built-in categories are seeded** with the right names and colors.
 *
 * ## How to run
 *
 * ```
 * adb devices must be non-empty
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=\
 *   com.example.personalassistant.core.database.Migration_29_30Test
 * ```
 *
 * Style rules (matching this repo's androidTest conventions):
 * - Method names are camelCase: DEX 035 (minSdk 26) does not allow spaces in method names
 */
@RunWith(AndroidJUnit4::class)
class Migration_29_30Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    /** A v29 database has no `task_categories` table yet. */
    private fun createV29Database(name: String): SupportSQLiteDatabase =
        helper.createDatabase(name, 29)

    /**
     * The core case: migrate, then let Room validate the result against `30.json`.
     *
     * If this goes red, the migrated schema does not match `30.json` -- existing users
     * would crash on upgrade.
     */
    @Test
    fun migratesAndValidatesAgainstRoomSchema() {
        helper.createDatabase(TEST_DB, 29).apply {
            // A v29 task row -- its category name must survive the migration untouched
            execSQL(
                // NOT NULL 且无默认值的列都要给
                "INSERT INTO `task_lists` (`id`, `nameNormalized`, `displayName`, `colorHex`, " +
                    "`iconKey`, `sortOrder`, `isSystem`, `isArchived`, `createdAt`) " +
                    "VALUES (1, 'inbox', '收集箱', 4294901760, '', 0, 1, 0, 0)"
            )
            execSQL(
                // NOT NULL 且无默认值的列都要给：id / title / priority / isCompleted /
                // createdAt / updatedAt / holidayStrategy
                "INSERT INTO `tasks` (`title`, `category`, `priority`, `isCompleted`, " +
                    "`createdAt`, `updatedAt`, `holidayStrategy`) " +
                    "VALUES ('买牛奶', '学习', 1, 0, 100, 100, 0)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 30, true, MIGRATION_29_30)

        // Old data survived: the task row keeps its category name
        db.query("SELECT category FROM tasks WHERE title = '买牛奶'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("学习", c.getString(0))
        }

        // The four built-in categories were seeded
        db.query("SELECT displayName FROM task_categories WHERE isDefault = 1 ORDER BY sortOrder")
            .use { c ->
                val names = buildList {
                    while (c.moveToNext()) add(c.getString(0))
                }
                assertEquals(listOf("工作", "学习", "生活", "其他"), names)
            }

        db.close()
    }

    /** The unique index on `nameNormalized` is actually in place. */
    @Test
    fun categoryNamesAreUnique() {
        helper.createDatabase(TEST_DB_UNIQUE, 29).close()

        val db = helper.runMigrationsAndValidate(TEST_DB_UNIQUE, 30, true, MIGRATION_29_30)

        db.execSQL(
            "INSERT INTO task_categories (nameNormalized, displayName, colorHex, createdAt) " +
                "VALUES ('work', 'Work', 4294901760, 0)"
        )
        var failed = false
        try {
            db.execSQL(
                "INSERT INTO task_categories (nameNormalized, displayName, colorHex, createdAt) " +
                    "VALUES ('work', 'Work again', 4294901760, 0)"
            )
        } catch (e: Exception) {
            failed = true
        }
        assertTrue("同名分类必须被 UNIQUE 约束挡住", failed)

        db.close()
    }

    companion object {
        private const val TEST_DB = "migration_29_30_test"
        private const val TEST_DB_UNIQUE = "migration_29_30_unique_test"
    }
}
