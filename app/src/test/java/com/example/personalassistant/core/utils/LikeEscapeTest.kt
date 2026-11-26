package com.example.personalassistant.core.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [LikeEscape] 的回归测试（Phase 31 · 2.2）
 *
 * ## 为什么这条验收标准必须在 JVM 上能测
 *
 * 计划里的验收标准是「搜 `50%` 不命中『50』；搜 `a_b` 不命中『axb』」。
 * 但 DAO 层的测试要跑真 SQLite（项目没引 Robolectric），只能放 androidTest，
 * 需要设备 —— 常规回归跑不到。
 *
 * 而测试里的 Fake Repository 以前是「剥掉两端的 `%` 再做普通子串匹配」：
 * 用户搜 `50%`，Fake 拿 `50%` 去做 `contains` 匹配，**恰好命中不了**「50」
 * —— 也就是说 Fake 天然「对」，测不出真 SQL 的通配符误命中。
 *
 * 现在 Fake 与真 SQL 共用 [LikeEscape.matches] 这一份语义，
 * 这两条断言就能在 JVM 上真的跑起来。
 */
class LikeEscapeTest {

    // ===== escape =====

    @Test
    fun `escapes the percent sign`() {
        assertEquals("50\\%", LikeEscape.escape("50%"))
    }

    @Test
    fun `escapes the underscore`() {
        assertEquals("a\\_b", LikeEscape.escape("a_b"))
    }

    @Test
    fun `escapes the backslash itself`() {
        assertEquals("a\\\\b", LikeEscape.escape("a\\b"))
    }

    @Test
    fun `leaves plain text untouched`() {
        assertEquals("工作", LikeEscape.escape("工作"))
        assertEquals("abc123", LikeEscape.escape("abc123"))
    }

    @Test
    fun `escapes an empty string to an empty string`() {
        assertEquals("", LikeEscape.escape(""))
    }

    // ===== contains =====

    @Test
    fun `contains wraps with wildcards and escapes the body`() {
        assertEquals("%50\\%%", LikeEscape.contains("50%"))
    }

    @Test
    fun `contains of plain text is just the wildcard shell`() {
        assertEquals("%工作%", LikeEscape.contains("工作"))
    }

    @Test
    fun `contains of an empty string is two wildcards`() {
        assertEquals("%%", LikeEscape.contains(""))
    }

    // ===== matches：本次改造的核心验收标准 =====

    @Test
    fun `searching for 50 percent does not match 50`() {
        val pattern = LikeEscape.contains("50%")
        assertFalse("搜「50%」不该命中「50」", LikeEscape.matches(pattern, "50"))
        assertFalse(LikeEscape.matches(pattern, "50 元"))
        assertFalse(LikeEscape.matches(pattern, "打折 50"))
    }

    @Test
    fun `searching for 50 percent still matches the literal text`() {
        val pattern = LikeEscape.contains("50%")
        assertTrue("搜「50%」应该命中字面量「50%」", LikeEscape.matches(pattern, "全场 50% 折扣"))
        assertTrue(LikeEscape.matches(pattern, "50%"))
    }

    @Test
    fun `searching for a underscore does not match a single character`() {
        val pattern = LikeEscape.contains("a_b")
        assertFalse("搜「a_b」不该命中「axb」", LikeEscape.matches(pattern, "axb"))
        assertFalse(LikeEscape.matches(pattern, "abb"))
    }

    @Test
    fun `searching for a underscore still matches the literal text`() {
        val pattern = LikeEscape.contains("a_b")
        assertTrue(LikeEscape.matches(pattern, "变量 a_b 的说明"))
        assertTrue(LikeEscape.matches(pattern, "a_b"))
    }

    @Test
    fun `a plain search still matches`() {
        val pattern = LikeEscape.contains("工作")
        assertTrue(LikeEscape.matches(pattern, "今天工作很忙"))
        assertTrue(LikeEscape.matches(pattern, "工作"))
        assertFalse(LikeEscape.matches(pattern, "休息"))
    }

    @Test
    fun `a latin search still matches`() {
        val pattern = LikeEscape.contains("report")
        assertTrue(LikeEscape.matches(pattern, "monthly report"))
        // SQLite 的 LIKE 默认对 ASCII **大小写不敏感** —— 用 ignoreCase 复刻这一点
        assertTrue(LikeEscape.matches(pattern, "REPORT", ignoreCase = true))
        // 默认区分大小写（Fake 的既有行为，避免影响其它搜索测试）
        assertFalse(LikeEscape.matches(pattern, "REPORT"))
    }

    @Test
    fun `a backslash in the query is treated as a literal`() {
        val pattern = LikeEscape.contains("a\\b")
        assertTrue(LikeEscape.matches(pattern, "路径 a\\b"))
        assertFalse(LikeEscape.matches(pattern, "路径 axb"))
    }

    @Test
    fun `an empty pattern matches everything`() {
        assertTrue(LikeEscape.matches(LikeEscape.contains(""), "任意内容"))
    }

    // ===== 与「包装前的裸输入」的等价性 =====

    @Test
    fun `a percent in the query never acts as a wildcard`() {
        // 这是整件事的核心：模式串里的 % 必须只来自包装，不能来自用户输入
        val pattern = LikeEscape.contains("%%")
        // 两个用户输入的 % 都被转义 → 只匹配字面量 "%%"
        assertTrue(LikeEscape.matches(pattern, "%%"))
        assertFalse(LikeEscape.matches(pattern, "%"))
        assertFalse(LikeEscape.matches(pattern, "任意内容"))
    }
}
