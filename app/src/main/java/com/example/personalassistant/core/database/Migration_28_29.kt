package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migration 28 → 29：分类预算总开关从 DataStore 迁进 Room（Phase 32 B1）
 *
 * ## 目标
 *
 * `user_profiles` 表加一列 `categoryBudgetEnabled`（INTEGER NOT NULL DEFAULT 0）。
 *
 * ## 为什么挪
 *
 * 分类预算的总开关（「要不要显示分类预算这一块」）原来存在 DataStore 里 ——
 * 而 **DataStore 的内容不进备份**。用户换了手机、或者从备份恢复之后，
 * 这个开关会静默回到默认值（关），用户得重新去设置里打开一次。
 * 别的设置（分类、流水、预算额度）都跟着备份走，就它不跟，看着就不对劲。
 *
 * 挪进 Room 之后，它跟着数据库一起备份、一起恢复。
 *
 * ## ⚠️ 为什么加在 `user_profiles` 上（而不是新建一张表）
 *
 * 这次只**加一列**，不新建表 —— 迁移的改动面越小，真机验证的成本越低。
 * `user_profiles` 是「账户」表，分类预算的数据（`category_budgets`）本来就是**按账户隔离**的，
 * 把开关放在同一个账户行上，语义正好对齐：**这个账户要不要显示分类预算**。
 *
 * ## ⚠️ DEFAULT 必须与实体逐字一致
 *
 * 迁移里写 `DEFAULT 0`，实体里就必须是 `defaultValue = "0"` ——
 * Room 会拿 `PRAGMA table_info.dflt_value`（原文 `0`）与注解比对，
 * 写成 `"0.0"` 或不写都会被判 schema 不匹配，**而且编译期看不出来**，
 * 只在真机跑 `runMigrationsAndValidate` 时才炸。
 * （`UserProfileEntity.initialBalance` 的注释里也写了同一条规矩。）
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_28_29 = object : Migration(28, 29) {
    override fun migrate(database: SupportSQLiteDatabase) {
        migration28To29Statements().forEach { database.execSQL(it) }
    }
}

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_27_28] 的做法）。
 *
 * SQLite 的 `ALTER TABLE ... ADD COLUMN` **不允许**带外键约束 / UNIQUE / PRIMARY KEY，
 * 这一列是普通列，没问题。
 */
internal fun migration28To29Statements(): List<String> = listOf(
    "ALTER TABLE `user_profiles` ADD COLUMN `categoryBudgetEnabled` INTEGER NOT NULL DEFAULT 0",
)
