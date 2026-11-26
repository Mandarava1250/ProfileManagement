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
 * Phase 31 3.3：`Migration_27_28`（记账金额 `REAL` 元 → `INTEGER` 分）的迁移测试。
 *
 * ## 这个测试守的是什么
 *
 * 迁移不只是「把值乘 100」—— SQLite 没有「改列类型」的语法，
 * 所以必须**重建表**（见 [Migration_27_28] 的类注释）。
 * 重建表最容易出错的三处：
 *
 * 1. **列的声明类型**必须是 `INTEGER`（Room 2.6.1 按 **affinity** 比对类型，
 *    `REAL` 与 `INTEGER` 的 affinity 不等 → 不重建就报
 *    `Migration didn't properly handle: transactions`）；
 * 2. **数值换算**必须精确（`10.10` 元 → `1010` 分，不是 `1010.0`、也不是 `1009`）；
 * 3. **索引 / 外键**必须原样重建（少了索引，Room 校验同样会红）。
 *
 * ## ⚠️ 运行前提
 *
 * 需要 `app/schemas/com.example.personalassistant.core.database.AppDatabase/27.json`
 * 与 `28.json`（Room 编译期导出）。本仓库当前只到 `26.json`，
 * 剩下的 schema 快照由主任务构建时生成。
 */
@RunWith(AndroidJUnit4::class)
class Migration_27_28Test {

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

    @Test
    fun `金额从元迁移成分是精确的`() {
        val db = helper.createDatabase(TEST_DB, 27)

        // 老库：金额是 REAL（元）
        db.execSQL(
            "INSERT INTO `user_profiles` (`id`, `name`, `createdAt`, `initialBalance`) " +
                "VALUES (1, '默认账户', 0, 10.10)"
        )
        db.execSQL(
            "INSERT INTO `categories` (`id`, `accountId`, `name`, `type`, `color`, `isDefault`, `sortOrder`) " +
                "VALUES (1, 1, '餐饮', 0, '#FF0000', 0, 0)"
        )
        db.execSQL(
            "INSERT INTO `transactions` " +
                "(`id`, `accountId`, `amount`, `type`, `categoryId`, `date`, `createdAt`, `source`) " +
                "VALUES (1, 1, 10.10, 0, 1, 0, 0, '手动')"
        )
        db.execSQL(
            "INSERT INTO `monthly_budgets` " +
                "(`id`, `accountId`, `yearMonth`, `totalAmount`, `isAutoRefresh`, `carryOverEnabled`, " +
                "`warningThreshold`, `createdAt`, `updatedAt`) " +
                "VALUES (1, 1, '2026-08', 3000.50, 1, 1, 100.25, 0, 0)"
        )
        db.execSQL(
            "INSERT INTO `daily_pools` " +
                "(`id`, `accountId`, `date`, `dailyBudget`, `remainingAmount`, `totalSpentToday`, " +
                "`totalIncomeToday`, `carryOver`, `lastUpdated`) " +
                "VALUES (1, 1, 0, 100.00, 88.88, 12.34, 1.22, 0.00, 0)"
        )
        db.execSQL(
            "INSERT INTO `category_budgets` (`id`, `accountId`, `categoryId`, `yearMonth`, `amount`) " +
                "VALUES (1, 1, 1, '2026-08', 500.00)"
        )
        db.execSQL(
            "INSERT INTO `recurring_expenses` " +
                "(`id`, `accountId`, `categoryId`, `name`, `amount`, `dayOfMonth`, `enabled`, `createdAt`, `updatedAt`) " +
                "VALUES (1, 1, 1, '房租', 2500.00, 1, 1, 0, 0)"
        )
        db.execSQL(
            "INSERT INTO `coin_pools` (`id`, `accountId`, `balance`, `createdAt`, `updatedAt`, `lastSettledDate`) " +
                "VALUES (1, 1, 33.33, 0, 0, 0)"
        )
        db.execSQL(
            "INSERT INTO `coin_pool_settlements` (`id`, `accountId`, `date`, `amount`, `ym`, `createdAt`) " +
                "VALUES (1, 1, 0, 7.77, '2026-08', 0)"
        )
        db.execSQL(
            "INSERT INTO `tasks` (`id`, `title`, `priority`, `isCompleted`, `createdAt`, `updatedAt`, " +
                "`holidayStrategy`, `amount`, `isPinned`) " +
                "VALUES (1, '买菜', 0, 0, 0, 0, 'NONE', 19.99, 0)"
        )

        // 迁移到 v28（并跑 Room 的 schema 校验）
        val migrated = helper.runMigrationsAndValidate(TEST_DB, 28, true, MIGRATION_27_28)

        // ===== 逐表逐列断言：元 → 分，精确 =====
        assertEquals(1010L, queryLong(migrated, "SELECT `initialBalance` FROM `user_profiles` WHERE `id` = 1"))
        assertEquals(1010L, queryLong(migrated, "SELECT `amount` FROM `transactions` WHERE `id` = 1"))
        assertEquals(300050L, queryLong(migrated, "SELECT `totalAmount` FROM `monthly_budgets` WHERE `id` = 1"))
        assertEquals(10025L, queryLong(migrated, "SELECT `warningThreshold` FROM `monthly_budgets` WHERE `id` = 1"))
        assertEquals(10000L, queryLong(migrated, "SELECT `dailyBudget` FROM `daily_pools` WHERE `id` = 1"))
        assertEquals(8888L, queryLong(migrated, "SELECT `remainingAmount` FROM `daily_pools` WHERE `id` = 1"))
        assertEquals(1234L, queryLong(migrated, "SELECT `totalSpentToday` FROM `daily_pools` WHERE `id` = 1"))
        assertEquals(122L, queryLong(migrated, "SELECT `totalIncomeToday` FROM `daily_pools` WHERE `id` = 1"))
        assertEquals(0L, queryLong(migrated, "SELECT `carryOver` FROM `daily_pools` WHERE `id` = 1"))
        assertEquals(50000L, queryLong(migrated, "SELECT `amount` FROM `category_budgets` WHERE `id` = 1"))
        assertEquals(250000L, queryLong(migrated, "SELECT `amount` FROM `recurring_expenses` WHERE `id` = 1"))
        assertEquals(3333L, queryLong(migrated, "SELECT `balance` FROM `coin_pools` WHERE `id` = 1"))
        assertEquals(777L, queryLong(migrated, "SELECT `amount` FROM `coin_pool_settlements` WHERE `id` = 1"))
        assertEquals(1999L, queryLong(migrated, "SELECT `amount` FROM `tasks` WHERE `id` = 1"))
    }

    @Test
    fun `迁移后列的声明类型是 INTEGER`() {
        val db = helper.createDatabase(TEST_DB_2, 27)
        db.execSQL(
            "INSERT INTO `user_profiles` (`id`, `name`, `createdAt`, `initialBalance`) " +
                "VALUES (1, '默认账户', 0, 1.0)"
        )
        val migrated = helper.runMigrationsAndValidate(TEST_DB_2, 28, true, MIGRATION_27_28)

        // Room 按 affinity 比对列类型：REAL 与 INTEGER 不等价，
        // 所以光把值换算成整数不够，声明类型必须真的变成 INTEGER。
        migrated.query("PRAGMA table_info(`transactions`)").use { c ->
            val typeIndex = c.getColumnIndexOrThrow("type")
            var found = false
            while (c.moveToNext()) {
                if (c.getString(c.getColumnIndexOrThrow("name")) == "amount") {
                    assertEquals("INTEGER", c.getString(typeIndex))
                    found = true
                }
            }
            assertEquals(true, found)
        }
    }

    @Test
    fun `索引和外键在重建后仍然存在`() {
        val db = helper.createDatabase(TEST_DB_3, 27)
        db.execSQL(
            "INSERT INTO `user_profiles` (`id`, `name`, `createdAt`, `initialBalance`) " +
                "VALUES (1, '默认账户', 0, 0.0)"
        )
        val migrated = helper.runMigrationsAndValidate(TEST_DB_3, 28, true, MIGRATION_27_28)

        migrated.query("PRAGMA index_list(`transactions`)").use { c ->
            var indexCount = 0
            while (c.moveToNext()) indexCount++
            assertEquals(true, indexCount >= 10)
        }
    }

    companion object {
        private const val TEST_DB = "migration-27-28"
        private const val TEST_DB_2 = "migration-27-28-type"
        private const val TEST_DB_3 = "migration-27-28-index"
    }
}
