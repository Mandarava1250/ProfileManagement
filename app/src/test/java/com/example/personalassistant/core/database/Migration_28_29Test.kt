package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MIGRATION_28_29] 的 JVM 单测（Phase 32 B1）
 *
 * 这里只能断言「SQL 语句形状对」；「在真实 SQLite 上按序执行成功，
 * 且结果符合 Room schema 校验」要在设备上验（androidTest）。
 */
class Migration_28_29Test {

    @Test
    fun `迁移给 user_profiles 加一列 categoryBudgetEnabled`() {
        val statements = migration28To29Statements()
        assertEquals(1, statements.size)
        assertEquals(
            "ALTER TABLE `user_profiles` ADD COLUMN `categoryBudgetEnabled` INTEGER NOT NULL DEFAULT 0",
            statements[0],
        )
    }

    @Test
    fun `DEFAULT 与实体的 defaultValue 逐字一致`() {
        // Room 拿 PRAGMA table_info.dflt_value 与注解比对 —— 写成 "0.0" 或不写都会在真机上被判不匹配，
        // 而这个错编译期看不出来。实体里写的是 defaultValue = "0"。
        assertTrue(migration28To29Statements()[0].contains("DEFAULT 0"))
    }

    @Test
    fun `App 数据库版本已经升到 29`() {
        // ⚠️ 这条断言的是**当前**的 schema 版本，不是 MIGRATION_28_29 自己的版本 ——
        // 后续 Phase 34 又加了 v30，所以这里要跟着升（迁移本身的版本由
        // 「迁移给 user_profiles 加一列」那条用例守着）。
        assertEquals(35, APP_DATABASE_VERSION)
    }

    @Test
    fun `新迁移已注册进 ALL_MIGRATIONS`() {
        assertTrue(
            "MIGRATION_28_29 必须注册进 ALL_MIGRATIONS，否则老用户升级时 Room 找不到迁移",
            AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_28_29 },
        )
    }
}
