package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 24 → 25：新建固定支出表 `recurring_expenses`（Phase 30 记账改造 · 固定支出）
 *
 * ## 目标
 *
 * 新建一张表 `recurring_expenses` —— 房租 / 会员费 / 话费这类**每月自动发生**的支出。
 * 用户登记一次，之后每个账期到日子自动生成一笔流水。
 *
 * ## ⚠️ 新表形状必须与 Room 生成的 DDL 逐字一致
 *
 * Room 在编译期生成 `25.json`（schema 快照），运行期靠 `TableInfo` 比对
 * 「迁移出来的表」与「Entity 声明的表」—— 不一致就抛
 * `Migration didn't properly handle: recurring_expenses`。
 *
 * 要点：
 * - `id` 用 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`（对应 `autoGenerate = true`）
 * - Long → `INTEGER NOT NULL`；Double → `REAL NOT NULL`；String → `TEXT NOT NULL`
 * - ⚠️ **只有 `accountId` 有 DEFAULT 1** —— 实体上写了
 *   `@ColumnInfo(name = "accountId", defaultValue = "1")`，Room 生成的 25.json 里就有
 *   `defaultValue: "1"`，SQL 这里必须同样写 `DEFAULT 1`。
 *   Room 2.6 的列比对是**双向**的：一边有 DEFAULT 另一边没有，同样算不匹配。
 * - `lastGeneratedYearMonth` 可空且**不写 DEFAULT**（SQLite 的 `dflt_value` 必须是 NULL）
 * - 索引名用 Room 的命名规则 `index_recurring_expenses_<cols>`
 *
 * ## ⚠️ 外键有**两条**
 *
 * 1. `accountId → user_profiles.id`（CASCADE / NO ACTION）—— 删账户连带删固定支出
 * 2. `(accountId, categoryId) → categories(accountId, id)`（RESTRICT / CASCADE）
 *    —— 与 `transactions` 同款的复合外键，挡住跨账户串账
 *
 * 外键动作必须与 Entity 声明**完全一致**：实体没写 `onUpdate` → Room 默认 `NO ACTION`，
 * 写 `CASCADE` 的话迁移出来的表与 Room 生成的 25.json 对不上 → 运行期崩。
 *
 * ## 幂等
 *
 * 建表 / 建索引用 `CREATE ... IF NOT EXISTS`；迁移在 SQLite 里只跑一次，不重复执行。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration24To25Statements().forEach { database.execSQL(it) }
    }
}

/** 固定支出表名 */
internal const val RECURRING_EXPENSES_TABLE = "recurring_expenses"

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_23_24] 的做法）。
 */
internal fun migration24To25Statements(): List<String> = buildList {
    add(createRecurringExpensesTableSql())
    add(createRecurringExpensesAccountIndexSql())
    add(createRecurringExpensesCategoryIndexSql())
}

/**
 * v25 的 `recurring_expenses` 目标表结构（**必须与 Room 生成的形状逐字一致**）。
 *
 * ⚠️ `accountId` 的 `DEFAULT 1` 要跟实体上的
 * `@ColumnInfo(name = "accountId", defaultValue = "1")` 对上；
 * 其余列**不要**加 DEFAULT。
 */
internal fun createRecurringExpensesTableSql(): String = """
    CREATE TABLE IF NOT EXISTS `$RECURRING_EXPENSES_TABLE` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `categoryId` INTEGER NOT NULL,
        `name` TEXT NOT NULL,
        `amount` REAL NOT NULL,
        `dayOfMonth` INTEGER NOT NULL,
        `enabled` INTEGER NOT NULL,
        `lastGeneratedYearMonth` TEXT,
        `createdAt` INTEGER NOT NULL,
        `updatedAt` INTEGER NOT NULL,
        FOREIGN KEY(`accountId`) REFERENCES `user_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
        FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`) ON UPDATE CASCADE ON DELETE RESTRICT
    )
""".trimIndent()

/** 复合索引：`accountId` —— 管理页「某账户的固定支出」走它 */
internal fun createRecurringExpensesAccountIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_recurring_expenses_accountId` " +
        "ON `$RECURRING_EXPENSES_TABLE` (`accountId`)"

/** 单列索引：`categoryId` —— 删分类前的引用计数走它 */
internal fun createRecurringExpensesCategoryIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_recurring_expenses_categoryId` " +
        "ON `$RECURRING_EXPENSES_TABLE` (`categoryId`)"
