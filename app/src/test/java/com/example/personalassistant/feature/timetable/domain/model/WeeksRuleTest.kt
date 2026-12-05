package com.example.personalassistant.feature.timetable.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WeeksRule] 的单元测试
 *
 * 重点验证**往返一致**：`decode(encode(x)) == x`。
 * 编码错一次，用户课表上的这门课就一整学期不显示 —— 这种 bug 必须被测住。
 */
class WeeksRuleTest {

    @Test
    fun `空集合编码成空串（全学期）`() {
        assertEquals("", WeeksRule.encode(emptySet()))
    }

    @Test
    fun `单个周次不带横线`() {
        assertEquals("5", WeeksRule.encode(setOf(5)))
    }

    @Test
    fun `连续的一段编码成区间`() {
        assertEquals("1-3", WeeksRule.encode(setOf(1, 2, 3)))
    }

    @Test
    fun `多段用逗号连接`() {
        assertEquals("1-3,7-9", WeeksRule.encode(setOf(1, 2, 3, 7, 8, 9)))
    }

    @Test
    fun `离散周次逐个列出`() {
        assertEquals("1,3,5", WeeksRule.encode(setOf(1, 3, 5)))
    }

    @Test
    fun `编码时忽略非正数`() {
        assertEquals("1-2", WeeksRule.encode(setOf(-1, 0, 1, 2)))
    }

    @Test
    fun `解码区间`() {
        assertEquals((1..16).toSet(), WeeksRule.decode("1-16"))
    }

    @Test
    fun `解码离散值`() {
        assertEquals(setOf(1, 3, 5), WeeksRule.decode("1,3,5"))
    }

    @Test
    fun `解码多段混合`() {
        assertEquals(
            (setOf(1, 2, 3, 4, 5, 6, 7, 8) + setOf(10, 11, 12, 13, 14, 15, 16)),
            WeeksRule.decode("1-8,10-16"),
        )
    }

    @Test
    fun `空串解成空集合`() {
        assertTrue(WeeksRule.decode("").isEmpty())
        assertTrue(WeeksRule.decode(null).isEmpty())
        assertTrue(WeeksRule.decode("   ").isEmpty())
    }

    @Test
    fun `非法片段被丢弃而不是抛异常`() {
        // "abc" 整个丢掉，"5-" 丢掉，"9-3"（结束早于开始）丢掉
        assertEquals(setOf(2), WeeksRule.decode("abc,2,5-,9-3"))
    }

    @Test
    fun `编码解码往返一致`() {
        val cases = listOf(
            emptySet<Int>(),
            setOf(1),
            setOf(1, 2, 3),
            setOf(1, 3, 5),
            setOf(1, 2, 3, 7, 8, 9),
            (1..18).toSet(),
            setOf(16, 17, 18),
        )
        cases.forEach { original ->
            assertEquals(original, WeeksRule.decode(WeeksRule.encode(original)))
        }
    }

    @Test
    fun `全选单周双周的快捷集合`() {
        assertEquals((1..16).toSet(), WeeksRule.all(16))
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13, 15), WeeksRule.odd(16))
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14, 16), WeeksRule.even(16))
    }

    @Test
    fun `coversAll 判断是否覆盖全周数`() {
        assertTrue(WeeksRule.coversAll((1..16).toSet(), 16))
        assertFalse(WeeksRule.coversAll((1..15).toSet(), 16))
        assertFalse(WeeksRule.coversAll(setOf(2, 4), 16))
        assertFalse(WeeksRule.coversAll(emptySet(), 16))
    }

    // ===== 判定 =====

    @Test
    fun `空规则表示全学期都上课`() {
        assertTrue(WeeksRule.appliesToWeek(1, null))
        assertTrue(WeeksRule.appliesToWeek(16, ""))
        assertTrue(WeeksRule.appliesToWeek(16, "   "))
    }

    @Test
    fun `区间判定命中两端`() {
        assertTrue(WeeksRule.appliesToWeek(1, "1-16"))
        assertTrue(WeeksRule.appliesToWeek(16, "1-16"))
        assertTrue(WeeksRule.appliesToWeek(8, "1-16"))
        assertFalse(WeeksRule.appliesToWeek(17, "1-16"))
        assertFalse(WeeksRule.appliesToWeek(0, "1-16"))
    }

    @Test
    fun `离散规则逐个匹配`() {
        assertTrue(WeeksRule.appliesToWeek(3, "1,3,5"))
        assertFalse(WeeksRule.appliesToWeek(4, "1,3,5"))
    }

    @Test
    fun `多段规则任一段命中即可`() {
        assertTrue(WeeksRule.appliesToWeek(2, "1-8,10-16"))
        assertTrue(WeeksRule.appliesToWeek(12, "1-8,10-16"))
        assertFalse(WeeksRule.appliesToWeek(9, "1-8,10-16"))
    }

    @Test
    fun `非法片段不会让整条规则崩掉`() {
        // "abc" 这段判不出，但 "1-8" 这段能命中
        assertTrue(WeeksRule.appliesToWeek(3, "abc,1-8"))
        assertFalse(WeeksRule.appliesToWeek(9, "abc,1-8"))
    }

    // ===== Phase 31：单周 token 的三处口径必须一致 =====

    /**
     * 规则串里写 `"0"` → 不算第 0 周命中。
     *
     * 以前 `appliesToWeek` 不过滤 ≤ 0 的单周 token，而 `decode` / `segmentsOf` 过滤 ——
     * 于是同一份规则串「显示」（true）与「判冲突」（false）两套结论。
     * 现在三处一致：单周 token 一律要求 > 0。
     */
    @Test
    fun `单周 token 为 0 时三处口径一致`() {
        // 显示：不算命中
        assertFalse(WeeksRule.appliesToWeek(0, "0"))
        assertFalse(WeeksRule.appliesToWeek(1, "0"))
        // 解码：解不出
        assertTrue(WeeksRule.decode("0").isEmpty())
        // 判冲突：没有公共周次
        assertFalse(WeeksRule.overlap("0", "1").isConflicting)
        assertFalse(WeeksRule.overlap("0", "0").isConflicting)
    }

    /**
     * 「第 0 周」是学期开始**之前**那一周 —— `clampWeekNumber` 的下界刻意是 0。
     *
     * ⚠️ 这里改的是**规则串里写 "0"** 的解析，不是 `clampWeekNumber` 的下界。
     * 区间分支（`"0-16"`）本来就含 0，且 decode / segmentsOf 也含 0 → 三处依然一致。
     */
    @Test
    fun `第 0 周本身仍然是合法周号`() {
        assertTrue(WeeksRule.appliesToWeek(0, "0-16"))
        assertFalse(WeeksRule.appliesToWeek(0, "1-16"))
    }
}
