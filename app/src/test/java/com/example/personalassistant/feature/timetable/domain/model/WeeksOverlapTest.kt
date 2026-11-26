package com.example.personalassistant.feature.timetable.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 31 2.5：周次规则的**相交**判定（[WeeksRule.overlap]）
 *
 * 为什么单独测：
 * 冲突检测的**必要条件**是「两边周次有公共部分」。
 * 判定错了会直接变成用户可见的错误 —— 「1-8 周」和「9-16 周」被判成撞课，
 * 用户明明一次都没同时上过，却被拦着不让保存。
 *
 * 解析口径必须与 [WeeksRule.appliesToWeek] **完全一致**（非法片段整段丢弃），
 * 否则会出现「日历上显示不上课，冲突检测却说撞」。
 */
class WeeksOverlapTest {

    @Test
    fun `两边都是全学期 → 交集是全学期 判冲突`() {
        val overlap = WeeksRule.overlap(null, null)

        assertTrue("两边都全学期 → 一定撞", overlap.isConflicting)
        assertTrue(overlap.wholeSemester)
        assertEquals("全学期", overlap.describe())
    }

    @Test
    fun `空串等价于全学期`() {
        val overlap = WeeksRule.overlap("", "")

        assertTrue(overlap.isConflicting)
        assertTrue(overlap.wholeSemester)
    }

    @Test
    fun `一边全学期一边有限 → 交集就是那一边`() {
        val overlap = WeeksRule.overlap(null, "1-8")

        assertTrue(overlap.isConflicting)
        assertFalse(overlap.wholeSemester)
        assertEquals(listOf(1..8), overlap.segments)
        assertEquals("1-8 周", overlap.describe())
    }

    @Test
    fun `周次区间完全不相交 → 不算冲突`() {
        val overlap = WeeksRule.overlap("1-8", "9-16")

        assertFalse("1-8 和 9-16 一次都不会同时上", overlap.isConflicting)
        assertTrue(overlap.segments.isEmpty())
        assertEquals("无重叠周次", overlap.describe())
    }

    @Test
    fun `周次区间部分重叠 → 取交集`() {
        val overlap = WeeksRule.overlap("1-8", "5-16")

        assertTrue(overlap.isConflicting)
        assertEquals(listOf(5..8), overlap.segments)
    }

    @Test
    fun `边界相接也算有公共周次`() {
        // 8 和 9 不相邻 → 但 1-8 与 8-16 有公共周次 8
        val overlap = WeeksRule.overlap("1-8", "8-16")

        assertTrue(overlap.isConflicting)
        assertEquals(listOf(8..8), overlap.segments)
    }

    @Test
    fun `离散周次与区间求交`() {
        val overlap = WeeksRule.overlap("1,3,5", "3-7")

        assertTrue(overlap.isConflicting)
        // 3 和 5 相邻（3 的下一周是 4，但 4 不在交集里）→ 两段，不合并
        assertEquals(listOf(3..3, 5..5), overlap.segments)
    }

    @Test
    fun `离散周次完全不相交 → 不算冲突`() {
        val overlap = WeeksRule.overlap("1,3,5", "2,4,6")

        assertFalse(overlap.isConflicting)
    }

    @Test
    fun `混合规则求交`() {
        val overlap = WeeksRule.overlap("1-8,10-16", "7-10")

        assertTrue(overlap.isConflicting)
        assertEquals(listOf(7..8, 10..10), overlap.segments)
    }

    @Test
    fun `相邻的段会被合并成一段`() {
        // 1-3 与 4-6 → 连续 → 合并成 1-6
        val overlap = WeeksRule.overlap("1-3,4-6", "1-6")

        assertTrue(overlap.isConflicting)
        assertEquals(listOf(1..6), overlap.segments)
        assertEquals("1-6 周", overlap.describe())
    }

    @Test
    fun `非法片段整段丢弃 与 appliesToWeek 同口径`() {
        // "abc" 解析不出来 → 整段丢弃；"9-x" 也丢弃 → 只剩 1-8
        val overlap = WeeksRule.overlap("abc,1-8,9-x", "1-16")

        assertTrue(overlap.isConflicting)
        assertEquals(listOf(1..8), overlap.segments)
    }

    @Test
    fun `applyToWeek 与 overlap 的判定一致`() {
        // 关键不变量：对任意周次 w，
        // 「w 在 a 里 且 w 在 b 里」 ⇔ 「w 在交集里」
        val rules = listOf(
            null to null,
            null to "1-8",
            "1-8" to "9-16",
            "1-8" to "5-16",
            "1,3,5" to "3-7",
            "1-8,10-16" to "7-10",
        )
        for ((a, b) in rules) {
            val overlap = WeeksRule.overlap(a, b)
            for (week in 1..20) {
                val bothApply = WeeksRule.appliesToWeek(week, a) && WeeksRule.appliesToWeek(week, b)
                assertEquals(
                    "a=$a b=$b week=$week",
                    bothApply,
                    overlap.appliesToWeek(week),
                )
            }
        }
    }
}
