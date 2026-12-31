package com.example.personalassistant.feature.finance.domain.util

import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.TodayRemainingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 批次 C：「今日剩余」纯计算的 JVM 单测
 *
 * 覆盖：
 * - FIXED / AUTO 两种口径的公式
 * - 边界：未设预算（null）/ 已超支（负数）/ 剩余 1 天 / 剩余天数含今天
 *
 * ## 单位：整数「分」（Phase 31 3.3）
 *
 * 金额 Long 化之后，本计算器的入参与返回值**都是分**，所以这里的字面量全是分：
 * `300000L` = 3000 元、`100000L` = 1000 元。
 * 用 `3000.0`（元）写断言是错的 —— 那测的是另一套单位。
 */
class TodayRemainingCalculatorTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    // ==================== FIXED ====================

    @Test
    fun `FIXED returns month remaining`() {
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.FIXED,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            remainingDays = 10,
        )
        assertEquals(200000L, result!!)
    }

    @Test
    fun `FIXED ignores remainingDays`() {
        val a = TodayRemainingCalculator.compute(TodayRemainingMode.FIXED, 300000L, 100000L, 10)
        val b = TodayRemainingCalculator.compute(TodayRemainingMode.FIXED, 300000L, 100000L, 1)
        assertEquals(a!!, b!!)
    }

    // ==================== AUTO ====================

    @Test
    fun `AUTO divides by remaining days`() {
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.AUTO,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            remainingDays = 10,
        )
        assertEquals(20000L, result!!)
    }

    @Test
    fun `AUTO with one remaining day equals FIXED`() {
        val auto = TodayRemainingCalculator.compute(TodayRemainingMode.AUTO, 300000L, 100000L, 1)
        val fixed = TodayRemainingCalculator.compute(TodayRemainingMode.FIXED, 300000L, 100000L, 1)
        assertEquals(fixed!!, auto!!)
    }

    @Test
    fun `AUTO with zero remaining days is treated as one day`() {
        // 剩余天数最少 1 天：不能出现除以 0
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.AUTO,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            remainingDays = 0,
        )
        assertEquals(200000L, result!!)
    }

    @Test
    fun `AUTO with negative remaining days is treated as one day`() {
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.AUTO,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            remainingDays = -5,
        )
        assertEquals(200000L, result!!)
    }

    /**
     * AUTO 摊销是**整数除法**：余数直接截断到分。
     *
     * 2000 元 ÷ 15 天 = 133.3333… 元 → 13333 分（不是 13334 分）。
     * 宁可少给 1 分，也不要把用户「今天还能花多少」报高。
     */
    @Test
    fun `AUTO truncates the remainder to cents`() {
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.AUTO,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            remainingDays = 15,
        )
        assertEquals(13333L, result!!)
    }

    // ==================== 边界 ====================

    @Test
    fun `null budget returns null in FIXED`() {
        assertNull(
            TodayRemainingCalculator.compute(TodayRemainingMode.FIXED, null, 100000L, 10)
        )
    }

    @Test
    fun `null budget returns null in AUTO`() {
        assertNull(
            TodayRemainingCalculator.compute(TodayRemainingMode.AUTO, null, 100000L, 10)
        )
    }

    @Test
    fun `null expense is treated as zero`() {
        val result = TodayRemainingCalculator.compute(TodayRemainingMode.FIXED, 300000L, null, 10)
        assertEquals(300000L, result!!)
    }

    @Test
    fun `FIXED overspend returns negative`() {
        val result = TodayRemainingCalculator.compute(TodayRemainingMode.FIXED, 300000L, 500000L, 10)
        assertEquals(-200000L, result!!)
    }

    @Test
    fun `AUTO overspend returns negative`() {
        // 超支时**不钳到 0** —— 用户要看出「超了多少」
        val result = TodayRemainingCalculator.compute(TodayRemainingMode.AUTO, 300000L, 500000L, 10)
        assertEquals(-20000L, result!!)
    }

    // ==================== 剩余天数含今天（账期口径）===================

    /**
     * 账期剩余天数是**账期**口径，不是自然月口径。
     *
     * 截止日 = 1 时，8 月账期 = `[08-01, 09-01)`（左闭右开，连续切分）。
     * 8/31 是这个账期的**最后一天** —— 9/1 已经属于 9 月账期了。
     * 所以「含今天」= 只剩今天这一天 = **1 天**。
     *
     * ⚠️ 别写成 2 天：那是把 9/1 也算进 8 月账期了，
     * 与 [BillingCycle] 「上一段的终点 = 下一段的起点」的切分规则冲突。
     * [BillingCycle] 自己的 KDoc 也写明「截止日 = 1 号时等价于
     * `daysInMonth - dayOfMonth + 1`」= 31 − 31 + 1 = 1。
     */
    @Test
    fun `remaining days includes today`() {
        // 截止日 = 1（自然月）：8 月 31 日是 8 月账期的最后一天 → 只剩今天 1 天
        val date = LocalDate.of(2026, 8, 31)
        val days = BillingCycle.remainingDays(date, MonthCutoffPolicy(), zone)
        assertEquals(1, days)
    }

    @Test
    fun `remaining days at least one on the last day of cycle`() {
        // 截止日 = 1：8 月 30 日 → 8/30 + 8/31 = 2 天
        val date = LocalDate.of(2026, 8, 30)
        val days = BillingCycle.remainingDays(date, MonthCutoffPolicy(), zone)
        assertEquals(2, days)
    }

    /**
     * 截止日 ≠ 1 时，账期天数与自然月天数**完全不同** —— 这组对照用来钉死口径。
     *
     * 截止日 = 15 时，8 月账期 = `[08-15, 09-15)`：
     * - 8/14 属于 7 月账期（`[07-15, 08-15)`）→ 只剩 1 天
     *   （自然月口径会算成 8 月还剩 17 天 —— 差 16 天）
     * - 8/31 属于 8 月账期 → 还剩 15 天
     *   （自然月口径会算成只剩 1 天 —— 差 14 天）
     *
     * 「今日剩余」按自然月摊销会在月初摊得太多、月末摊得太少，
     * 所以这里必须走账期天数。
     */
    @Test
    fun `cycle remaining days differ from natural month days`() {
        val policy = MonthCutoffPolicy(cutoffDay = 15, effectiveFromYm = "1970-01")

        // 8/14 落在 7 月账期，账期只剩今天 1 天（自然月还剩 17 天）
        assertEquals(
            1,
            BillingCycle.remainingDays(LocalDate.of(2026, 8, 14), policy, zone),
        )
        // 8/31 落在 8 月账期，账期还剩 8/31 ~ 9/14 共 15 天（自然月只剩 1 天）
        assertEquals(
            15,
            BillingCycle.remainingDays(LocalDate.of(2026, 8, 31), policy, zone),
        )
    }

    @Test
    fun `compute with date and policy uses cycle remaining days`() {
        // 2026-08-31：截止日 = 1 时，8 月账期只剩今天 → 1 天
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.AUTO,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            today = LocalDate.of(2026, 8, 31),
            policy = MonthCutoffPolicy(),
            zone = zone,
        )
        // 200000 / 1 = 200000（不是 / 2 —— 9/1 不属于 8 月账期）
        assertEquals(200000L, result!!)
    }

    /**
     * AUTO 口径按**账期**天数摊销，不是自然月天数。
     *
     * 截止日 = 15 时 8/31 的账期还剩 15 天 → 200000 / 15。
     * 若实现误用自然月天数（只剩 1 天），这里会得到 200000 而不是 13333。
     */
    @Test
    fun `AUTO spreads over cycle days not natural month days`() {
        val result = TodayRemainingCalculator.compute(
            mode = TodayRemainingMode.AUTO,
            monthBudgetTotal = 300000L,
            monthExpense = 100000L,
            today = LocalDate.of(2026, 8, 31),
            policy = MonthCutoffPolicy(cutoffDay = 15, effectiveFromYm = "1970-01"),
            zone = zone,
        )
        assertEquals(13333L, result!!)
    }

    // ==================== monthRemaining ====================

    @Test
    fun `monthRemaining null budget returns null`() {
        assertNull(TodayRemainingCalculator.monthRemaining(null, 10000L))
    }

    @Test
    fun `monthRemaining is budget minus expense`() {
        assertEquals(200000L, TodayRemainingCalculator.monthRemaining(300000L, 100000L)!!)
    }

    @Test
    fun `card title follows display mode`() {
        assertEquals("本月剩余", TodayRemainingMode.FIXED.cardTitle)
        assertEquals("今日可用", TodayRemainingMode.AUTO.cardTitle)
    }
}
