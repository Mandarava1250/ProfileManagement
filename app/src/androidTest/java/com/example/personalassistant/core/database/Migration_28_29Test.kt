package com.example.personalassistant.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 32 B1：`Migration_28_29`（分类预算总开关进 Room）的 **instrumented 真跑**。
 *
 * ## 这个测试守的是什么
 *
 * JVM 那边（`app/src/test/.../Migration_28_29Test`）只能断言「SQL 语句形状对」——
 * 它看不见真实 SQLite 的执行结果，也拿不到 Room 的 schema 校验。
 *
 * 这里守的是那一半：
 *
 * 1. **`runMigrationsAndValidate(name, 29, …)` 通过** —— Room 会拿 `29.json`
 *    逐表逐列比对迁移后的库结构。列名、列序、声明类型、NOT NULL、DEFAULT、外键、
 *    索引，任何一处对不上都会在这里红。
 *    ⚠️ 迁移里的 `DEFAULT 0` 与实体上的 `defaultValue = "0"` 必须**逐字一致**：
 *    Room 拿 `PRAGMA table_info.dflt_value` 与注解比对，这个错编译期看不出来。
 * 2. **老数据不受影响**：v28 库里的账户行，迁移后其它列的值不变。
 * 3. **新列的默认值是「关」**：分类预算总开关原来在 DataStore 里，
 *    迁移进来的老用户没有这一列的旧值 → 只能按默认「关」处理。
 *    （真正的旧值由 `CategoryBudgetSettingsImpl` 在**第一次读**时从 DataStore 接管。）
 *
 * ## 跑法
 *
 * ```
 * adb devices 非空
 * ./gradlew :app:connectedDebugAndroidTest \
 *   -Pandroid.testInstrumentationRunnerArguments.class=
 *   com.example.personalassistant.core.database.Migration_28_29Test
 * ```
 *
 * 风格守则（与本仓库 androidTest 约定一致）：
 * - 方法名一律 camelCase：DEX 035（minSdk 26）不允许方法名含空格
 */
@RunWith(AndroidJUnit4::class)
class Migration_28_29Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    private fun queryLong(db: SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { c ->
            c.moveToFirst()
            c.getLong(0)
        }

    /** v28 库里 `user_profiles` 还没有 `categoryBudgetEnabled` 这一列。 */
    private fun createV28Database(name: String): SupportSQLiteDatabase =
        helper.createDatabase(name, 28)

    private fun insertProfile(db: SupportSQLiteDatabase, id: Long, name: String, balance: Long) {
        // v28 的 user_profiles 列：id / name / avatarUri(可空) / createdAt / initialBalance
        // （initialBalance 在 v28 已经是 INTEGER 分 —— v27→v28 那次迁移改的）
        db.execSQL(
            "INSERT INTO `user_profiles` (`id`, `name`, `createdAt`, `initialBalance`) " +
                "VALUES ($id, '$name', 0, $balance)"
        )
    }

    /**
     * 核心用例：迁移 + Room 的 schema 逐字段校验。
     *
     * 这一条红了就说明迁移后的库跟 `29.json` 对不上 —— 老用户升级就会炸。
     */
    @Test
    fun migrationPassesRoomSchemaValidation() {
        val db = createV28Database(TEST_DB)
        insertProfile(db, id = 1L, name = "默认账户", balance = 1000L)

        // 这一句做两件事：跑迁移 + 拿 29.json 逐表逐列校验
        helper.runMigrationsAndValidate(TEST_DB, 29, true, MIGRATION_28_29)
    }

    /** 老账户行迁移后，其它列的值不能被碰。 */
    @Test
    fun existingRowsKeepTheirValues() {
        val db = createV28Database(TEST_DB_2)
        insertProfile(db, id = 1L, name = "默认账户", balance = 12345L)

        val migrated = helper.runMigrationsAndValidate(TEST_DB_2, 29, true, MIGRATION_28_29)

        assertEquals("默认账户", queryString(migrated, "SELECT `name` FROM `user_profiles` WHERE `id` = 1"))
        assertEquals(12345L, queryLong(migrated, "SELECT `initialBalance` FROM `user_profiles` WHERE `id` = 1"))
        assertEquals(0L, queryLong(migrated, "SELECT `createdAt` FROM `user_profiles` WHERE `id` = 1"))
    }

    /**
     * 新列对老行来说是「关」。
     *
     * 老用户没有这个开关的旧值（它在 DataStore 里），迁移时只能按默认处理。
     * 真正的旧值由 `CategoryBudgetSettingsImpl` 在第一次读时从 DataStore 接管。
     */
    @Test
    fun newColumnDefaultsToDisabledForExistingRows() {
        val db = createV28Database(TEST_DB_3)
        insertProfile(db, id = 1L, name = "默认账户", balance = 0L)

        val migrated = helper.runMigrationsAndValidate(TEST_DB_3, 29, true, MIGRATION_28_29)

        assertEquals(
            "老用户的分类预算开关迁移后应为关闭（0）",
            0L,
            queryLong(migrated, "SELECT `categoryBudgetEnabled` FROM `user_profiles` WHERE `id` = 1"),
        )
    }

    /**
     * 列的声明形状：NOT NULL + DEFAULT 0。
     *
     * DEFAULT 与实体上的 `defaultValue = "0"` 必须**逐字一致** ——
     * Room 拿 `PRAGMA table_info.dflt_value` 与注解比对，不一致只在这里红。
     */
    @Test
    fun newColumnIsNotNullWithDefaultZero() {
        val db = createV28Database(TEST_DB_4)
        insertProfile(db, id = 1L, name = "默认账户", balance = 0L)

        val migrated = helper.runMigrationsAndValidate(TEST_DB_4, 29, true, MIGRATION_28_29)

        migrated.query("PRAGMA table_info(`user_profiles`)").use { c ->
            val nameIndex = c.getColumnIndexOrThrow("name")
            val notNullIndex = c.getColumnIndexOrThrow("notnull")
            val defaultIndex = c.getColumnIndexOrThrow("dflt_value")
            var found = false
            while (c.moveToNext()) {
                if (c.getString(nameIndex) == "categoryBudgetEnabled") {
                    assertEquals("必须是 NOT NULL", 1, c.getInt(notNullIndex))
                    assertEquals("DEFAULT 必须逐字等于 0", "0", c.getString(defaultIndex))
                    found = true
                }
            }
            assertEquals("user_profiles 里必须有 categoryBudgetEnabled 这一列", true, found)
        }
    }

    private fun queryString(db: SupportSQLiteDatabase, sql: String): String =
        db.query(sql).use { c ->
            c.moveToFirst()
            c.getString(0)
        }

    companion object {
        private const val TEST_DB = "migration-28-29"
        private const val TEST_DB_2 = "migration-28-29-values"
        private const val TEST_DB_3 = "migration-28-29-default"
        private const val TEST_DB_4 = "migration-28-29-column"
    }
}
