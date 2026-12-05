package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 27 → 28：记账金额从 `Double`（元）根治为 `Long`（分）（Phase 31 3.3）
 *
 * ## 目标
 *
 * 把「记账金额」相关的 **14 列 / 9 张表**从 `REAL`（元）改成 `INTEGER`（分）。
 *
 * 9 张表：`tasks` / `user_profiles` / `coin_pools` / `coin_pool_settlements` /
 * `recurring_expenses` / `transactions` / `category_budgets` / `monthly_budgets` /
 * `daily_pools`。
 * 14 列：上面 9 张表里的金额列（`daily_pools` 一张表就占 5 列，
 * `monthly_budgets` 占 2 列 —— `totalAmount` 与 `warningThreshold`）。
 *
 * 为什么不直接 `ALTER TABLE ... ` 改类型：SQLite **没有**「改列类型」的语法。
 * 唯一的办法是 SQLite 官方文档里的「12 步改表法」：
 * 建新表 → 搬数据 → 删旧表 → 改名 → 重建索引。
 *
 * ## ⚠️ 为什么必须真的重建表（而不是只把值换成整数）
 *
 * Room 运行期靠 `TableInfo` 比对「迁移出来的表」与「Entity 声明的表」，
 * 而 Room 2.6.1 的列类型比较是**按 affinity**（`if (affinity != other.affinity) return false`，
 * 见 `androidx/room/util/TableInfo.kt`）——
 * `REAL` 的 affinity 是 REAL，Kotlin `Long` 对应的 `INTEGER` 的 affinity 是 INTEGER，
 * **两者不等** → 直接抛 `Migration didn't properly handle: transactions`。
 *
 * 所以「只 UPDATE 值不改列类型」是过不了 Room 校验的，列的**声明类型**必须变成 `INTEGER`。
 *
 * ## 数值换算
 *
 * `CAST(ROUND(amount * 100) AS INTEGER)`：
 * - `amount * 100`：元 → 分
 * - `ROUND`：四舍五入到整数（SQLite 的 `ROUND` 是「远离零」舍入，
 *   所以 `-10.10` → `-1010`，负数金额也对称）
 * - `CAST(... AS INTEGER)`：把 `ROUND` 的结果固化成整数
 *
 * ⚠️ 注意 SQLite 的 `REAL` 列有 REAL affinity：整数存进去也会变成浮点表示。
 * 所以**光把值换算成整数还不够** —— 必须重建表让列的**声明类型**变成 `INTEGER`，
 * 否则 SQLite 仍会把整数往浮点上塞。
 *
 * ## ⚠️ 为什么用 `legacy_alter_table`
 *
 * 重建的标准流程是「改名 → 建新表 → 搬数据 → 删旧表 → 改名回来」。
 * 中间那次 `ALTER TABLE ... RENAME TO` 在 SQLite 3.25+ 会**改写其它表里指向它的外键**
 * （把 `REFERENCES tasks(id)` 改成 `REFERENCES tasks_old(id)`）——
 * 于是最后 `DROP TABLE tasks_old` 会级联删掉子表的数据。
 *
 * `PRAGMA legacy_alter_table = ON` 恢复 3.25 之前的行为：**改名不动任何外键子句**。
 * 于是：
 * - 别的表始终指向**原表名**（`tasks` / `user_profiles` …），
 *   而这个原表名在下一步就被新表占上了 → 外键自始至终指向同一个「名字 + 同一批 id」；
 * - 被删的永远是 `<表名>_old`，**没有任何表指向它** → `DROP` 不会触发级联删除。
 *
 * 老设备（SQLite < 3.25，Android API 26~28）不认这个 pragma，
 * 但它**本来**就是「不改写外键」的旧行为 → 行为一致。
 *
 * ## ⚠️ `tasks` 为什么单独两步插入
 *
 * `tasks.parentTaskId` 是**自引用外键**（指向 `tasks.id`）。
 * 往新表里 `INSERT ... SELECT` 时，外键检查要求「父行已经在表里」，
 * 而父任务本来是靠插入顺序排在子任务前面的 —— 一旦顺序不对就报外键错。
 *
 * 修法（两步）：
 * 1. 先把 `parentTaskId` 全写成 NULL 插入（此时没有任何外键指向别人）；
 * 2. 再用一条 `UPDATE` 把真正的父 id 写回去 —— 此时**所有**行都已在表里，
 *    外键检查必然通过。
 *
 * ## ⚠️ 重建顺序
 *
 * 先重建**被引用的父表**（`user_profiles`），再重建引用它的子表
 * （`coin_pools` / `coin_pool_settlements` / `recurring_expenses`）：
 * 子表搬数据时外键要能在**父表**里查到同 id 的行，两边 id 一致才不报外键错。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_27_28 = object : Migration(27, 28) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration27To28Statements().forEach { database.execSQL(it) }
    }
}

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_26_27] 的做法）。
 *
 * 顺序即依赖顺序，见类注释的「重建顺序」。
 */
internal fun migration27To28Statements(): List<String> = buildList {
    // 改名不改写外键子句 —— 保住其它表对原表名的引用
    add("PRAGMA legacy_alter_table = ON")

    // ===== 1. tasks（自引用外键，单独两步插入）=====
    add("ALTER TABLE `tasks` RENAME TO `tasks_old`")
    add(createTasksV28Sql())
    add(insertTasksV28Sql())
    add(updateTasksParentTaskIdSql())
    add("DROP TABLE `tasks_old`")
    addAll(createTasksIndicesV28Sql())

    // ===== 2. user_profiles（coin_pools / coin_pool_settlements / recurring_expenses 的父表）=====
    add("ALTER TABLE `user_profiles` RENAME TO `user_profiles_old`")
    add(createUserProfilesV28Sql())
    add(insertUserProfilesV28Sql())
    add("DROP TABLE `user_profiles_old`")

    // ===== 3. coin_pools =====
    add("ALTER TABLE `coin_pools` RENAME TO `coin_pools_old`")
    add(createCoinPoolsV28Sql())
    add(insertCoinPoolsV28Sql())
    add("DROP TABLE `coin_pools_old`")
    addAll(createCoinPoolsIndicesV28Sql())

    // ===== 4. coin_pool_settlements =====
    add("ALTER TABLE `coin_pool_settlements` RENAME TO `coin_pool_settlements_old`")
    add(createCoinPoolSettlementsV28Sql())
    add(insertCoinPoolSettlementsV28Sql())
    add("DROP TABLE `coin_pool_settlements_old`")
    addAll(createCoinPoolSettlementsIndicesV28Sql())

    // ===== 5. recurring_expenses =====
    add("ALTER TABLE `recurring_expenses` RENAME TO `recurring_expenses_old`")
    add(createRecurringExpensesV28Sql())
    add(insertRecurringExpensesV28Sql())
    add("DROP TABLE `recurring_expenses_old`")
    addAll(createRecurringExpensesIndicesV28Sql())

    // ===== 6. transactions =====
    add("ALTER TABLE `transactions` RENAME TO `transactions_old`")
    add(createTransactionsV28Sql())
    add(insertTransactionsV28Sql())
    add("DROP TABLE `transactions_old`")
    addAll(createTransactionsIndicesV28Sql())

    // ===== 7. category_budgets =====
    add("ALTER TABLE `category_budgets` RENAME TO `category_budgets_old`")
    add(createCategoryBudgetsV28Sql())
    add(insertCategoryBudgetsV28Sql())
    add("DROP TABLE `category_budgets_old`")
    addAll(createCategoryBudgetsIndicesV28Sql())

    // ===== 8. monthly_budgets =====
    add("ALTER TABLE `monthly_budgets` RENAME TO `monthly_budgets_old`")
    add(createMonthlyBudgetsV28Sql())
    add(insertMonthlyBudgetsV28Sql())
    add("DROP TABLE `monthly_budgets_old`")
    addAll(createMonthlyBudgetsIndicesV28Sql())

    // ===== 9. daily_pools =====
    add("ALTER TABLE `daily_pools` RENAME TO `daily_pools_old`")
    add(createDailyPoolsV28Sql())
    add(insertDailyPoolsV28Sql())
    add("DROP TABLE `daily_pools_old`")
    addAll(createDailyPoolsIndicesV28Sql())

    // 还原连接级开关（别把 legacy 行为留给后面的语句）
    add("PRAGMA legacy_alter_table = OFF")
}

// =====================================================================================
// tasks
// =====================================================================================

/** v28 的 `tasks` 目标表结构（列名与 v27 完全一致，只有 `amount` 换了类型）。 */
internal fun createTasksV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `tasks` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `title` TEXT NOT NULL,
        `description` TEXT,
        `dueDate` INTEGER,
        `priority` INTEGER NOT NULL,
        `isCompleted` INTEGER NOT NULL,
        `category` TEXT,
        `reminderTime` INTEGER,
        `createdAt` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        `repeatType` TEXT,
        `repeatEndDate` INTEGER,
        `repeatDays` TEXT,
        `manualOrder` INTEGER,
        `holidayStrategy` TEXT NOT NULL,
        `listId` INTEGER DEFAULT 1,
        `parentTaskId` INTEGER,
        `amount` INTEGER,
        `startAt` INTEGER,
        `endAt` INTEGER,
        `completedAt` INTEGER,
        `isPinned` INTEGER NOT NULL DEFAULT 0,
        FOREIGN KEY(`listId`) REFERENCES `task_lists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE ,
        FOREIGN KEY(`parentTaskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )
""".trimIndent()

/**
 * 搬数据：`parentTaskId` 先写 NULL（见类注释「tasks 为什么单独两步插入」）。
 *
 * `amount` 的换算用 `CAST(ROUND(amount * 100) AS INTEGER)`；
 * `amount` 可空 → NULL 原样保留（`ROUND(NULL)` 是 NULL，`CAST(NULL)` 也是 NULL）。
 */
internal fun insertTasksV28Sql(): String = """
    INSERT INTO `tasks` (
        `id`, `title`, `description`, `dueDate`, `priority`, `isCompleted`, `category`,
        `reminderTime`, `createdAt`, `updatedAt`, `repeatType`, `repeatEndDate`, `repeatDays`,
        `manualOrder`, `holidayStrategy`, `listId`, `parentTaskId`, `amount`,
        `startAt`, `endAt`, `completedAt`, `isPinned`
    )
    SELECT
        `id`, `title`, `description`, `dueDate`, `priority`, `isCompleted`, `category`,
        `reminderTime`, `createdAt`, `updatedAt`, `repeatType`, `repeatEndDate`, `repeatDays`,
        `manualOrder`, `holidayStrategy`, `listId`, NULL,
        CAST(ROUND(`amount` * 100) AS INTEGER),
        `startAt`, `endAt`, `completedAt`, `isPinned`
    FROM `tasks_old`
""".trimIndent()

/** 第二步：把真正的父任务 id 写回去（此时所有行都已在表里，外键检查必然通过）。 */
internal fun updateTasksParentTaskIdSql(): String = """
    UPDATE `tasks`
    SET `parentTaskId` = (
        SELECT o.`parentTaskId` FROM `tasks_old` o WHERE o.`id` = `tasks`.`id`
    )
""".trimIndent()

/** v28 的 `tasks` 索引（名字 / 列序必须与 Room 生成的一致）。 */
internal fun createTasksIndicesV28Sql(): List<String> = listOf(
    "CREATE INDEX IF NOT EXISTS `index_tasks_dueDate` ON `tasks` (`dueDate`)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_isCompleted` ON `tasks` (`isCompleted`)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_priority` ON `tasks` (`priority`)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_dueDate_isCompleted` ON `tasks` (`dueDate`, `isCompleted`)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_isCompleted_priority_dueDate` ON `tasks` (`isCompleted` ASC, `priority` DESC, `dueDate` ASC)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_listId` ON `tasks` (`listId`)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_parentTaskId` ON `tasks` (`parentTaskId`)",
    "CREATE INDEX IF NOT EXISTS `index_tasks_listId_isCompleted_dueDate` ON `tasks` (`listId`, `isCompleted`, `dueDate`)",
)

// =====================================================================================
// user_profiles
// =====================================================================================

/** v28 的 `user_profiles` 目标表结构（`initialBalance` 由 `REAL` 改 `INTEGER`）。 */
internal fun createUserProfilesV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `user_profiles` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `name` TEXT NOT NULL,
        `avatarUri` TEXT,
        `createdAt` INTEGER NOT NULL,
        `initialBalance` INTEGER NOT NULL DEFAULT 0
    )
""".trimIndent()

/** 搬数据：`initialBalance` 元 → 分。 */
internal fun insertUserProfilesV28Sql(): String = """
    INSERT INTO `user_profiles` (`id`, `name`, `avatarUri`, `createdAt`, `initialBalance`)
    SELECT
        `id`, `name`, `avatarUri`, `createdAt`,
        CAST(ROUND(`initialBalance` * 100) AS INTEGER)
    FROM `user_profiles_old`
""".trimIndent()

// =====================================================================================
// coin_pools
// =====================================================================================

/** v28 的 `coin_pools` 目标表结构（`balance` 由 `REAL` 改 `INTEGER`）。 */
internal fun createCoinPoolsV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `coin_pools` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `balance` INTEGER NOT NULL,
        `note` TEXT,
        `createdAt` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        `lastSettledDate` INTEGER NOT NULL DEFAULT 0,
        FOREIGN KEY(`accountId`) REFERENCES `user_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )
""".trimIndent()

/** 搬数据：`balance` 元 → 分。 */
internal fun insertCoinPoolsV28Sql(): String = """
    INSERT INTO `coin_pools` (
        `id`, `accountId`, `balance`, `note`, `createdAt`, `updatedAt`, `lastSettledDate`
    )
    SELECT
        `id`, `accountId`, CAST(ROUND(`balance` * 100) AS INTEGER), `note`,
        `createdAt`, `updatedAt`, `lastSettledDate`
    FROM `coin_pools_old`
""".trimIndent()

/** v28 的 `coin_pools` 索引。 */
internal fun createCoinPoolsIndicesV28Sql(): List<String> = listOf(
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_coin_pools_accountId` ON `coin_pools` (`accountId`)",
)

// =====================================================================================
// coin_pool_settlements
// =====================================================================================

/** v28 的 `coin_pool_settlements` 目标表结构（`amount` 由 `REAL` 改 `INTEGER`）。 */
internal fun createCoinPoolSettlementsV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `coin_pool_settlements` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `date` INTEGER NOT NULL,
        `amount` INTEGER NOT NULL,
        `ym` TEXT NOT NULL,
        `createdAt` INTEGER NOT NULL,
        FOREIGN KEY(`accountId`) REFERENCES `user_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )
""".trimIndent()

/** 搬数据：`amount` 元 → 分。 */
internal fun insertCoinPoolSettlementsV28Sql(): String = """
    INSERT INTO `coin_pool_settlements` (`id`, `accountId`, `date`, `amount`, `ym`, `createdAt`)
    SELECT
        `id`, `accountId`, `date`, CAST(ROUND(`amount` * 100) AS INTEGER), `ym`, `createdAt`
    FROM `coin_pool_settlements_old`
""".trimIndent()

/** v28 的 `coin_pool_settlements` 索引。 */
internal fun createCoinPoolSettlementsIndicesV28Sql(): List<String> = listOf(
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_coin_pool_settlements_accountId_date` ON `coin_pool_settlements` (`accountId`, `date`)",
)

// =====================================================================================
// recurring_expenses
// =====================================================================================

/** v28 的 `recurring_expenses` 目标表结构（`amount` 由 `REAL` 改 `INTEGER`）。 */
internal fun createRecurringExpensesV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `recurring_expenses` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `categoryId` INTEGER NOT NULL,
        `name` TEXT NOT NULL,
        `amount` INTEGER NOT NULL,
        `dayOfMonth` INTEGER NOT NULL,
        `enabled` INTEGER NOT NULL,
        `lastGeneratedYearMonth` TEXT,
        `createdAt` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        FOREIGN KEY(`accountId`) REFERENCES `user_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE ,
        FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`) ON UPDATE CASCADE ON DELETE RESTRICT )
""".trimIndent()

/** 搬数据：`amount` 元 → 分。 */
internal fun insertRecurringExpensesV28Sql(): String = """
    INSERT INTO `recurring_expenses` (
        `id`, `accountId`, `categoryId`, `name`, `amount`, `dayOfMonth`, `enabled`,
        `lastGeneratedYearMonth`, `createdAt`, `updatedAt`
    )
    SELECT
        `id`, `accountId`, `categoryId`, `name`, CAST(ROUND(`amount` * 100) AS INTEGER),
        `dayOfMonth`, `enabled`, `lastGeneratedYearMonth`, `createdAt`, `updatedAt`
    FROM `recurring_expenses_old`
""".trimIndent()

/** v28 的 `recurring_expenses` 索引。 */
internal fun createRecurringExpensesIndicesV28Sql(): List<String> = listOf(
    "CREATE INDEX IF NOT EXISTS `index_recurring_expenses_accountId` ON `recurring_expenses` (`accountId`)",
    "CREATE INDEX IF NOT EXISTS `index_recurring_expenses_categoryId` ON `recurring_expenses` (`categoryId`)",
)

// =====================================================================================
// transactions
// =====================================================================================

/** v28 的 `transactions` 目标表结构（`amount` 由 `REAL` 改 `INTEGER`）。 */
internal fun createTransactionsV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `transactions` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `amount` INTEGER NOT NULL,
        `type` INTEGER NOT NULL,
        `categoryId` INTEGER NOT NULL,
        `date` INTEGER NOT NULL,
        `note` TEXT,
        `createdAt` INTEGER NOT NULL,
        `source` TEXT NOT NULL,
        `attachmentUri` TEXT,
        `transferAccountId` INTEGER,
        `transferPairId` TEXT,
        `linkedTaskId` INTEGER,
        FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`) ON UPDATE CASCADE ON DELETE RESTRICT )
""".trimIndent()

/** 搬数据：`amount` 元 → 分。 */
internal fun insertTransactionsV28Sql(): String = """
    INSERT INTO `transactions` (
        `id`, `accountId`, `amount`, `type`, `categoryId`, `date`, `note`,
        `createdAt`, `source`, `attachmentUri`, `transferAccountId`, `transferPairId`, `linkedTaskId`
    )
    SELECT
        `id`, `accountId`, CAST(ROUND(`amount` * 100) AS INTEGER), `type`, `categoryId`, `date`,
        `note`, `createdAt`, `source`, `attachmentUri`, `transferAccountId`, `transferPairId`,
        `linkedTaskId`
    FROM `transactions_old`
""".trimIndent()

/** v28 的 `transactions` 索引（10 条，名字 / 列序必须与 Room 生成的一致）。 */
internal fun createTransactionsIndicesV28Sql(): List<String> = listOf(
    "CREATE INDEX IF NOT EXISTS `index_transactions_date` ON `transactions` (`date`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_type` ON `transactions` (`type`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_linkedTaskId` ON `transactions` (`linkedTaskId`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_date_type` ON `transactions` (`date`, `type`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_type_categoryId_date` ON `transactions` (`type`, `categoryId`, `date`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_accountId_date` ON `transactions` (`accountId`, `date`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_accountId_type` ON `transactions` (`accountId`, `type`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_transferPairId` ON `transactions` (`transferPairId`)",
    "CREATE INDEX IF NOT EXISTS `index_transactions_accountId_categoryId` ON `transactions` (`accountId`, `categoryId`)",
)

// =====================================================================================
// category_budgets
// =====================================================================================

/** v28 的 `category_budgets` 目标表结构（`amount` 由 `REAL` 改 `INTEGER`）。 */
internal fun createCategoryBudgetsV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `category_budgets` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `categoryId` INTEGER NOT NULL,
        `yearMonth` TEXT NOT NULL,
        `amount` INTEGER NOT NULL,
        FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE )
""".trimIndent()

/** 搬数据：`amount` 元 → 分。 */
internal fun insertCategoryBudgetsV28Sql(): String = """
    INSERT INTO `category_budgets` (`id`, `accountId`, `categoryId`, `yearMonth`, `amount`)
    SELECT
        `id`, `accountId`, `categoryId`, `yearMonth`, CAST(ROUND(`amount` * 100) AS INTEGER)
    FROM `category_budgets_old`
""".trimIndent()

/** v28 的 `category_budgets` 索引。 */
internal fun createCategoryBudgetsIndicesV28Sql(): List<String> = listOf(
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_category_budgets_accountId_categoryId_yearMonth` ON `category_budgets` (`accountId`, `categoryId`, `yearMonth`)",
    "CREATE INDEX IF NOT EXISTS `index_category_budgets_accountId_yearMonth` ON `category_budgets` (`accountId`, `yearMonth`)",
    "CREATE INDEX IF NOT EXISTS `index_category_budgets_categoryId` ON `category_budgets` (`categoryId`)",
)

// =====================================================================================
// monthly_budgets
// =====================================================================================

/**
 * v28 的 `monthly_budgets` 目标表结构。
 *
 * ⚠️ `warningThreshold` **计划清单里没列**，但它同样是金额（与「剩余金额」同量纲），
 * 必须一起转 —— 否则它还是 `REAL`，与 `INTEGER` 的剩余金额比较时 SQLite 会做隐式
 * 类型转换，浮点那侧的精度误差又漏了回来。
 */
internal fun createMonthlyBudgetsV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `monthly_budgets` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `yearMonth` TEXT NOT NULL,
        `totalAmount` INTEGER NOT NULL,
        `isAutoRefresh` INTEGER NOT NULL,
        `carryOverEnabled` INTEGER NOT NULL,
        `warningThreshold` INTEGER NOT NULL,
        `createdAt` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL
    )
""".trimIndent()

/** 搬数据：`totalAmount` / `warningThreshold` 元 → 分。 */
internal fun insertMonthlyBudgetsV28Sql(): String = """
    INSERT INTO `monthly_budgets` (
        `id`, `accountId`, `yearMonth`, `totalAmount`, `isAutoRefresh`, `carryOverEnabled`,
        `warningThreshold`, `createdAt`, `updatedAt`
    )
    SELECT
        `id`, `accountId`, `yearMonth`, CAST(ROUND(`totalAmount` * 100) AS INTEGER),
        `isAutoRefresh`, `carryOverEnabled`,
        CAST(ROUND(`warningThreshold` * 100) AS INTEGER), `createdAt`, `updatedAt`
    FROM `monthly_budgets_old`
""".trimIndent()

/** v28 的 `monthly_budgets` 索引。 */
internal fun createMonthlyBudgetsIndicesV28Sql(): List<String> = listOf(
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_monthly_budgets_accountId_yearMonth` ON `monthly_budgets` (`accountId`, `yearMonth`)",
)

// =====================================================================================
// daily_pools
// =====================================================================================

/** v28 的 `daily_pools` 目标表结构（5 个金额列由 `REAL` 改 `INTEGER`）。 */
internal fun createDailyPoolsV28Sql(): String = """
    CREATE TABLE IF NOT EXISTS `daily_pools` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `date` INTEGER NOT NULL,
        `dailyBudget` INTEGER NOT NULL,
        `remainingAmount` INTEGER NOT NULL,
        `totalSpentToday` INTEGER NOT NULL,
        `totalIncomeToday` INTEGER NOT NULL,
        `carryOver` INTEGER NOT NULL,
        `lastUpdated` INTEGER NOT NULL
    )
""".trimIndent()

/** 搬数据：5 个金额列元 → 分。 */
internal fun insertDailyPoolsV28Sql(): String = """
    INSERT INTO `daily_pools` (
        `id`, `accountId`, `date`, `dailyBudget`, `remainingAmount`,
        `totalSpentToday`, `totalIncomeToday`, `carryOver`, `lastUpdated`
    )
    SELECT
        `id`, `accountId`, `date`,
        CAST(ROUND(`dailyBudget` * 100) AS INTEGER),
        CAST(ROUND(`remainingAmount` * 100) AS INTEGER),
        CAST(ROUND(`totalSpentToday` * 100) AS INTEGER),
        CAST(ROUND(`totalIncomeToday` * 100) AS INTEGER),
        CAST(ROUND(`carryOver` * 100) AS INTEGER),
        `lastUpdated`
    FROM `daily_pools_old`
""".trimIndent()

/** v28 的 `daily_pools` 索引。 */
internal fun createDailyPoolsIndicesV28Sql(): List<String> = listOf(
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_pools_accountId_date` ON `daily_pools` (`accountId`, `date`)",
)
