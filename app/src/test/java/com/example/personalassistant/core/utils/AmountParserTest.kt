package com.example.personalassistant.core.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AmountParser] 的回归测试（Phase 31 · 2.1 输入守卫）
 *
 * ## 这个测试存在的理由
 *
 * Kotlin 的 `String.toDoubleOrNull()` **不是**「安全解析」：
 * 它底层是 `Double.parseDouble`，会接受 `"NaN"` / `"Infinity"` / `"-Infinity"`
 * 并返回对应的浮点值（而不是 null）。
 *
 * 这意味着项目里到处写的 `text.toDoubleOrNull()?.takeIf { it > 0.0 }` 里：
 * - `NaN` 因为「任何比较都是 false」被挡住了 ✓
 * - `Infinity` 因为 `Infinity > 0.0` 成立而**畅通无阻** ✗
 *
 * 一个无限大的金额落进 `transactions.amount`，之后每一笔 SUM 聚合都会被它带偏，
 * 而且用户界面上看不出任何异常 —— 这正是「静默算错」。
 */
class AmountParserTest {

    // ===== 正常输入 =====

    @Test
    fun `parses a plain decimal`() {
        assertEquals(12.34, AmountParser.parse("12.34")!!, 0.0001)
    }

    @Test
    fun `parses zero`() {
        assertEquals(0.0, AmountParser.parse("0")!!, 0.0001)
    }

    @Test
    fun `trims surrounding whitespace`() {
        assertEquals(50.0, AmountParser.parse("  50  ")!!, 0.0001)
    }

    @Test
    fun `parses a negative value when allowed`() {
        assertEquals(-20.0, AmountParser.parse("-20", allowNegative = true)!!, 0.0001)
    }

    // ===== NaN / Infinity：本次改造的核心 =====

    @Test
    fun `rejects NaN`() {
        assertNull("NaN 不是有效金额", AmountParser.parse("NaN"))
    }

    @Test
    fun `rejects Infinity`() {
        // 这条是旧实现漏掉的那个：Infinity >= 0 成立，旧守卫放行
        assertNull("Infinity 不是有效金额", AmountParser.parse("Infinity"))
    }

    @Test
    fun `rejects negative Infinity`() {
        assertNull(AmountParser.parse("-Infinity"))
    }

    @Test
    fun `rejects NaN even when negative is allowed`() {
        assertNull(AmountParser.parse("NaN", allowNegative = true))
    }

    @Test
    fun `rejects Infinity even when negative is allowed`() {
        assertNull(AmountParser.parse("Infinity", allowNegative = true))
    }

    @Test
    fun `rejects an overflowing exponent`() {
        assertNull(AmountParser.parse("1e308"))
    }

    // ===== 负数 / 上限 / 空 =====

    @Test
    fun `rejects a negative value by default`() {
        assertNull(AmountParser.parse("-1"))
    }

    @Test
    fun `rejects a value above the cap`() {
        assertNull(AmountParser.parse("999999999.99"))
    }

    @Test
    fun `accepts a value exactly at the cap`() {
        assertEquals(
            AmountParser.MAX_AMOUNT,
            AmountParser.parse(AmountParser.MAX_AMOUNT.toString())!!,
            0.01,
        )
    }

    @Test
    fun `rejects blank text`() {
        assertNull(AmountParser.parse(""))
        assertNull(AmountParser.parse("   "))
    }

    @Test
    fun `rejects non numeric text`() {
        assertNull(AmountParser.parse("abc"))
        assertNull(AmountParser.parse("12元"))
    }

    // ===== 带错误文案的版本 =====

    @Test
    fun `message variant returns the parsed value`() {
        val result = AmountParser.parseWithMessage("12.34")
        assertTrue(result is AmountParseResult.Ok)
        assertEquals(12.34, (result as AmountParseResult.Ok).value, 0.0001)
    }

    @Test
    fun `message variant explains an empty input`() {
        val result = AmountParser.parseWithMessage("")
        assertTrue(result is AmountParseResult.Invalid)
        assertEquals("请输入金额", (result as AmountParseResult.Invalid).message)
    }

    @Test
    fun `message variant explains a non numeric input`() {
        val result = AmountParser.parseWithMessage("abc")
        assertTrue(result is AmountParseResult.Invalid)
        assertTrue((result as AmountParseResult.Invalid).message.contains("abc"))
    }

    @Test
    fun `message variant explains a negative input`() {
        val result = AmountParser.parseWithMessage("-1")
        assertTrue(result is AmountParseResult.Invalid)
        assertEquals("金额不能是负数", (result as AmountParseResult.Invalid).message)
    }

    @Test
    fun `message variant explains an infinite input`() {
        val result = AmountParser.parseWithMessage("Infinity")
        assertTrue(result is AmountParseResult.Invalid)
        assertTrue((result as AmountParseResult.Invalid).message.contains("Infinity"))
    }

    // ===== 与 CurrencyFormatter 的联动 =====

    @Test
    fun `currency formatter rejects an infinite amount`() {
        // CurrencyFormatter.parse 以前是 `takeIf { it >= 0 }`，Infinity 能通过
        assertNull(CurrencyFormatter.parse("Infinity"))
        assertNull(CurrencyFormatter.parse("¥Infinity"))
    }

    @Test
    fun `currency formatter still parses normal amounts`() {
        assertEquals(1234L, CurrencyFormatter.parse("¥12.34"))
        assertEquals(123456L, CurrencyFormatter.parse("1,234.56"))
    }
}
