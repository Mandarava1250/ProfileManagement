package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 23 → 24：新建分类预算表 `category_budgets`（Phase 30 记账改造 · 分类预算）
 *
 * ## 目标
 *
 * 新建一张表 `category_budgets` —— 某账户某月给某个分类设的预算额度。
 * 改造前的预算只有总额度（`monthly_budgets` 一条），答不了「餐饮超了没」。
 *
 * ## ⚠️ 新表形状必须与 Room 生成的 DDL 逐字一致
 *
 * Room 在编译期生成 `24.json`（schema 快照），运行期靠 `TableInfo` 比对
 * 「迁移出来的表」与「Entity 声明的表」—— 不一致就抛
 * `Migration didn't properly handle: category_budgets`。
 *
 * 要点：
 * - `id` 用 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`（对应 `autoGenerate = true`）
 * - Long → `INTEGER NOT NULL`；Double → `REAL NOT NULL`；String → `TEXT NOT NULL`
 * - ⚠️ **只有 `accountId` 有 DEFAULT 1** —— 实体上写了
 *   `@ColumnInfo(name = "accountId", defaultValue = "1")`，Room 生成的 24.json 里就有
 *   `defaultValue: "1"`，SQL 这里必须同样写 `DEFAULT 1`。
 *   Room 2.6 的列比对是**双向**的：一边有 DEFAULT 另一边没有，同样算不匹配。
 * - 其余列**不要**写 DEFAULT（实体上没声明，两边必须一致）
 * - 索引名用 Room 的命名规则 `index_category_budgets_<cols>`
 *
 * ## ⚠️ 外键是**复合**的
 *
 * `categories.id` 跨账户重复（每个账户各有一套内置分类），
 * 单列外键会把 A 账户的预算挂到 B 账户同 id 的分类上。
 * 所以外键打在 `(accountId, categoryId)` → `categories(accountId, id)`。
 *
 * ## 幂等
 *
 * 建表 / 建索引用 `CREATE ... IF NOT EXISTS`；迁移在 SQLite 里只跑一次，不重复执行。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration23To24Statements().forEach { database.execSQL(it) }
    }
}

/** 分类预算表名 */
internal const val CATEGORY_BUDGETS_TABLE = "category_budgets"

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_22_23] 的做法）。
 */
internal fun migration23To24Statements(): List<String> = buildList {
    add(createCategoryBudgetsTableSql())
    add(createCategoryBudgetsUniqueIndexSql())
    add(createCategoryBudgetsAccountMonthIndexSql())
    add(createCategoryBudgetsCategoryIndexSql())
}

/**
 * v24 的 `category_budgets` 目标表结构（**必须与 Room 生成的形状逐字一致**）。
 *
 * ⚠️ `accountId` 的 `DEFAULT 1` 要跟实体上的
 * `@ColumnInfo(name = "accountId", defaultValue = "1")` 对上；
 * 其余列**不要**加 DEFAULT。
 */
internal fun createCategoryBudgetsTableSql(): String = """
    CREATE TABLE IF NOT EXISTS `$CATEGORY_BUDGETS_TABLE` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `accountId` INTEGER NOT NULL DEFAULT 1,
        `categoryId` INTEGER NOT NULL,
        `yearMonth` TEXT NOT NULL,
        `amount` REAL NOT NULL,
        FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE
    )
""".trimIndent()

/**
 * 唯一索引：`(accountId, categoryId, yearMonth)`
 *
 * 同一分类同一月只能有一条预算 —— 重复设置是覆盖，不是攒出两条。
 */
internal fun createCategoryBudgetsUniqueIndexSql(): String =
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_category_budgets_accountId_categoryId_yearMonth` " +
        "ON `$CATEGORY_BUDGETS_TABLE` (`accountId`, `categoryId`, `yearMonth`)"

/** 复合索引：`(accountId, yearMonth)` —— 预算页渲染「某月全部分类预算」走它 */
internal fun createCategoryBudgetsAccountMonthIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_category_budgets_accountId_yearMonth` " +
        "ON `$CATEGORY_BUDGETS_TABLE` (`accountId`, `yearMonth`)"

/** 单列索引：`categoryId` —— 删分类时连带找它的预算 */
internal fun createCategoryBudgetsCategoryIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_category_budgets_categoryId` " +
        "ON `$CATEGORY_BUDGETS_TABLE` (`categoryId`)"
