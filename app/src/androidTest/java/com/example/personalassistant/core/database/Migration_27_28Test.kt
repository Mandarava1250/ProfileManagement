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
 * ## ⚠️ 为什么 v27 库不是用 `createDatabase(name, 27)` 造的
 *
 * Room 只导出「当前 version」的 schema 快照，而项目从 v26 跳到 v28
 * （v27 与 v28 落在同一个构建周期）→ **`27.json` 从来没被导出过**。
 *
 * `createDatabase(name, 27)` 要去读 `27.json` → 读不到 → 直接抛异常 →
 * 那三个用例（含唯一能抓 DDL 不匹配的 `runMigrationsAndValidate`）
 * **从未真正执行过** —— 绿色的测试不代表迁移是对的。
 *
 * 所以这里改成：**用 `26.json` 建库 + 跑一遍 `MIGRATION_26_27`**，
 * 得到一个**货真价实的 v27** 库（见 [createV27Database] 的说明），
 * 再交给 `runMigrationsAndValidate(name, 28, …)` 升级到 v28 并校验。
 *
 * 只需要 `28.json`（存在）与 `26.json`（存在）—— **不再依赖缺失的 `27.json`**。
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

    /**
     * 造一个**真实的 v27** 库（不依赖缺失的 `27.json`）。
     *
     * ## 为什么是「26.json + 26→27 迁移」而不是「手搓 25 张表的 DDL」
     *
     * - v27 与 v26 的差别**只有一张表**：`event_exdates`
     *   （[MIGRATION_26_27] 就只建了它）。
     *   所以「26.json 建库 + 跑一遍 26→27」得到的就是**货真价实的 v27 结构** ——
     *   而且是**App 真实会跑的那条迁移**产出的，
     *   不可能与真机上那个 v27 库有出入。
     * - 手搓 DDL 得抄 25 张表的完整建表语句（列序、外键、索引都要逐字对），
     *   而且 `runMigrationsAndValidate` 迁移完会拿 **28.json** 逐表校验 ——
     *   抄错一张**根本没被改动**的表，整个用例就红了，
     *   而那个红跟被测的迁移毫无关系（测的就不是它了）。
     *
     * ## 为什么中间那一步不能走 `runMigrationsAndValidate(name, 27, …)`
     *
     * 那个入口也要读 `27.json`（读目标版本的 schema 来校验）→ 同样会炸。
     * 所以这里直接手跑 [MIGRATION_26_27] 的 `migrate()`，
     * 再把 `user_version` 推到 27 ——
     * 后面的 `runMigrationsAndValidate(name, 28, …)` 靠它判断
     * 「这是一个 v27 库，要升到 v28」。
     */
    private fun createV27Database(name: String): SupportSQLiteDatabase {
        val db = helper.createDatabase(name, 26)
        // 26 → 27：建 `event_exdates` 表（v26 与 v27 的唯一差别）
        MIGRATION_26_27.migrate(db)
        // 把 user_version 推到 27（= PRAGMA user_version = 27）
        db.version = 27
        return db
    }

    @Test
    fun `金额从元迁移成分是精确的`() {
        val db = createV27Database(TEST_DB)

        // 老库：金额是 REAL（元）
        db.execSQL(
            "INSERT INTO `user_profiles` (`id`, `name`, `createdAt`, `initialBalance`) " +
                "VALUES (1, '默认账户', 0, 10.10)"
        )
        db.execSQL(
            // ⚠️ `categories.iconName` 是 NOT NULL 且**没有 DEFAULT** —— 漏给就是
            // 「NOT NULL constraint failed: categories.iconName」。
            // （这条 INSERT 是照着 Room 生成的 DDL 逐列对过的，不是照着记忆写的。）
            "INSERT INTO `categories` " +
                "(`id`, `accountId`, `name`, `type`, `iconName`, `color`, `isDefault`, `sortOrder`) " +
                "VALUES (1, 1, '餐饮', 0, 'restaurant', '#FF0000', 0, 0)"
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
            // ⚠️ `holidayStrategy` 存的是枚举**名**（Room 默认按名字存），
            // 合法值只有 SKIP / ADVANCE / POSTPONE / KEEP_NORMAL —— 写 'NONE' 是非法值
            // （SQLite 不会拦，但 Room 读回来时会抛「非法枚举」）。
            "INSERT INTO `tasks` (`id`, `title`, `priority`, `isCompleted`, `createdAt`, `updatedAt`, " +
                "`holidayStrategy`, `amount`, `isPinned`) " +
                "VALUES (1, '买菜', 0, 0, 0, 0, 'SKIP', 19.99, 0)"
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
        val db = createV27Database(TEST_DB_2)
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
        val db = createV27Database(TEST_DB_3)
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

    /**
     * v27 建的 `event_exdates` 表在 v28 必须**原样还在**。
     *
     * 为什么要单独守这一条：`event_exdates` 是 v27 才建的表（`Migration_26_27`），
     * 而 `Migration_27_28` 重建了 9 张表 —— 如果它顺手把 `event_exdates` 弄丢了
     * （比如 `DROP TABLE` 没带上索引、或者建表语句抄错），
     * Room 的 schema 校验会红，但**只有这条断言**能说清「丢的是哪张表」。
     */
    @Test
    fun `v27 建的 event_exdates 表在 v28 仍然存在且索引完好`() {
        val db = createV27Database(TEST_DB_4)
        db.execSQL(
            "INSERT INTO `user_profiles` (`id`, `name`, `createdAt`, `initialBalance`) " +
                "VALUES (1, '默认账户', 0, 0.0)"
        )
        db.execSQL(
            // ⚠️ `events` 的 NOT NULL 列（title / date / isAllDay / color / createdAt /
            // updatedAt）**一个都不能少** —— Room 生成的 DDL 里它们没有 DEFAULT 子句，
            // 少给一个就是「NOT NULL constraint failed」。
            "INSERT INTO `events` " +
                "(`id`, `title`, `date`, `isAllDay`, `color`, `createdAt`, `updatedAt`) " +
                "VALUES (1, '例会', 0, 0, 0, 0, 0)"
        )
        db.execSQL(
            "INSERT INTO `event_exdates` (`eventId`, `exDate`) VALUES (1, 20700)"
        )

        val migrated = helper.runMigrationsAndValidate(TEST_DB_4, 28, true, MIGRATION_27_28)

        assertEquals(
            1L,
            queryLong(migrated, "SELECT COUNT(*) FROM `event_exdates` WHERE `eventId` = 1"),
        )
        migrated.query("PRAGMA index_list(`event_exdates`)").use { c ->
            var indexCount = 0
            while (c.moveToNext()) indexCount++
            assertEquals(
                "event_exdates 的唯一索引 (eventId, exDate) 必须在重建后仍然存在",
                true,
                indexCount >= 1,
            )
        }
    }

    companion object {
        private const val TEST_DB = "migration-27-28"
        private const val TEST_DB_2 = "migration-27-28-type"
        private const val TEST_DB_3 = "migration-27-28-index"
        private const val TEST_DB_4 = "migration-27-28-exdates"
    }
}
