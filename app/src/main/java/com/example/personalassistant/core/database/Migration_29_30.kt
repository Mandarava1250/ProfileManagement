package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 29 → 30：任务分类表（Phase 34）
 *
 * ## 目标
 *
 * 新建 `task_categories` —— 任务分类的「注册表」。
 *
 * 之前分类是**自由文本**（`tasks.category` 一列）+ 4 个写死的预设：
 * 用户能自己起名字，但自建分类**没有颜色、不能改名、不能删除**，
 * 筛选面板里也**选不到**。这张表补的就是「名字 + 颜色 + 可管理」。
 *
 * ⚠️ `tasks.category` 那一列**不动**，继续存分类**名字**而不是 id：
 * - 老数据零迁移（老任务的分类按名字兜底进候选列表）
 * - 改名 / 删分类不必级联改 `tasks` 的行
 *
 * ## ⚠️ DEFAULT 必须与实体逐字一致
 *
 * 迁移里写 `DEFAULT 0`，实体里就必须是 `defaultValue = "0"` ——
 * Room 会拿 `PRAGMA table_info.dflt_value`（原文 `0`）与注解比对，
 * 写成 `"0.0"` 或不写都会被判 schema 不匹配，**而且编译期看不出来**，
 * 只在真机跑 `runMigrationsAndValidate` 时才炸。
 *
 * ⚠️ `iconKey` 的默认值是**空字符串** —— 实体上写 `defaultValue = "''"`
 * （SQL 字面量里的两个单引号），迁移里写 `DEFAULT ''`。
 *
 * ## ⚠️ 新表形状必须与 Room 生成的 DDL 逐字一致
 *
 * 不一致就抛 `Migration didn't properly handle: task_categories`。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_29_30 = object : Migration(29, 30) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration29To30Statements().forEach { database.execSQL(it) }
    }
}

/** 任务分类表名 */
internal const val TASK_CATEGORIES_TABLE = "task_categories"

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_28_29] 的做法）。
 */
internal fun migration29To30Statements(): List<String> = buildList {
    add(createTaskCategoriesTableSql())
    add(createTaskCategoriesNameNormalizedIndexSql())
    add(createTaskCategoriesSortOrderIndexSql())
    // seed 4 个内置分类 —— 与 `DatabaseSeeds` 共用同一份 SQL（全新安装走那边）
    addAll(seedTaskCategoriesSql())
}

/**
 * v30 的 `task_categories` 目标表结构（**必须与 Room 生成的形状逐字一致**）。
 */
internal fun createTaskCategoriesTableSql(): String = """
    CREATE TABLE IF NOT EXISTS `$TASK_CATEGORIES_TABLE` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `nameNormalized` TEXT NOT NULL,
        `displayName` TEXT NOT NULL,
        `colorHex` INTEGER NOT NULL,
        `iconKey` TEXT NOT NULL DEFAULT '',
        `sortOrder` INTEGER NOT NULL DEFAULT 0,
        `isDefault` INTEGER NOT NULL DEFAULT 0,
        `createdAt` INTEGER NOT NULL DEFAULT 0
    )
""".trimIndent()

/** 唯一索引：`nameNormalized` —— 分类名大小写不敏感去重 */
internal fun createTaskCategoriesNameNormalizedIndexSql(): String =
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_task_categories_nameNormalized` " +
        "ON `$TASK_CATEGORIES_TABLE` (`nameNormalized`)"

/** 排序索引：`sortOrder` —— 抽屉 / 选择器按它升序列出 */
internal fun createTaskCategoriesSortOrderIndexSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_task_categories_sortOrder` " +
        "ON `$TASK_CATEGORIES_TABLE` (`sortOrder`)"

// seed 一个内置分类的 SQL 在 [seedTaskCategorySql]（core/database/DatabaseSeeds.kt）——
// 全新安装走 `DatabaseCallback.onCreate`，升级走这里，**两条路共用同一份**。
