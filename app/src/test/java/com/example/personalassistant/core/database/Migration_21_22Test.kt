package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 29：Migration 21 → 22 的 DDL 断言
 *
 * 这次加的 `weeks` 列是**可空**的（null = 沿用课程级的周次），所以跟
 * [Migration_20_21Test] 有两处**不一样**，而且都是刻意的：
 *
 * - **不带 DEFAULT**：可空列的默认值就是 NULL，不需要声明。
 *   反过来，如果当初做成 `NOT NULL DEFAULT ''`，就得多跑一条 UPDATE 回填，
 *   实体侧还得同步写 `@ColumnInfo(defaultValue = "''")` —— 两边一漂移
 *   就是运行期 `Migration didn't properly handle: course_sessions`。
 * - **不回填**：存量行天然是 NULL = 沿用课程级，渲染结果与迁移前**逐字节一致**。
 *
 * 可空 + 不回填，是这次设计里最省事也最安全的一处。
 */
class Migration_21_22Test {

    @Test
    fun `给课时表加 weeks 列`() {
        val sql = migration21To22Statements().first { it.contains("ADD COLUMN `weeks`") }
        assertTrue(sql.contains("ALTER TABLE `course_sessions`"))
        assertTrue(sql.contains("`weeks` TEXT"))
    }

    @Test
    fun `只有一条语句`() {
        assertEquals(1, migration21To22Statements().size)
    }

    @Test
    fun `weeks 列不带 DEFAULT`() {
        // 可空列不需要 DEFAULT —— 加了反而要求实体侧同步声明 defaultValue，
        // 两边一漂移就是运行期「迁移没处理好表」
        migration21To22Statements().forEach {
            assertTrue(
                "可空列不应带 DEFAULT：$it",
                !it.contains("DEFAULT"),
            )
        }
    }

    @Test
    fun `不回填——存量行天然沿用课程级`() {
        migration21To22Statements().forEach {
            assertTrue(
                "本次迁移不应回填（回填会让每个课时都「看起来有自己的周次」）：$it",
                !it.contains("UPDATE"),
            )
        }
    }

    @Test
    fun `不删表`() {
        migration21To22Statements().forEach {
            assertTrue(
                "本次迁移不得删表：$it",
                !it.contains("DROP TABLE"),
            )
        }
    }

    @Test
    fun `不删数据`() {
        migration21To22Statements().forEach {
            assertTrue(
                "本次迁移不得删数据：$it",
                !it.contains("DELETE FROM"),
            )
        }
    }

    @Test
    fun `不动 courses 表结构`() {
        // 本次迁移只给 course_sessions 加列，courses 表一行都不碰
        migration21To22Statements().forEach {
            assertTrue(
                "本次迁移不得 ALTER courses 表：$it",
                !it.contains("ALTER TABLE `courses`"),
            )
        }
    }

    @Test
    fun `迁移版本号是 21 到 22`() {
        assertEquals(21, MIGRATION_21_22.startVersion)
        assertEquals(22, MIGRATION_21_22.endVersion)
    }

    @Test
    fun `App 数据库版本至少已经升到 22`() {
        // Phase 30 又升到了 23 —— 这里只要求「至少到 22」，
        // 精确的版本断言放在 Migration_22_23Test 里（版本号只该由最新那个迁移来守）。
        assertTrue(APP_DATABASE_VERSION >= 22)
    }
}
