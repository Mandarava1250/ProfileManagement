package com.example.personalassistant.feature.finance.domain.util

import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Phase 30 记账改造：固定支出到期日排期（纯计算）
 *
 * 这里测的是「到期日落在哪个账期」—— 固定支出的幂等键就是账期月，
 * 算错账期就会重复生成或漏生成。
 */
class RecurringExpenseScheduleTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    /** 截止日 15 号（从 1970 起就生效） */
    private val cutoff15 = MonthCutoffPolicy(cutoffDay = 15, effectiveFromYm = "1970-01")

    /** 默认口径（1 号 = 自然月） */
    private val naturalMonth = MonthCutoffPolicy()

    // ===== dayOfMonth 边界 =====

    @Test
    fun `31 号在 2 月落到月末`() {
        // 2026 不是闰年 → 2 月只有 28 天
        assertEquals(
            LocalDate.of(2026, 2, 28),
            RecurringExpenseSchedule.dueDateIn(YearMonth.of(2026, 2), 31),
        )
    }

    @Test
    fun `30 号在 2 月同样落到月末`() {
        assertEquals(
            LocalDate.of(2026, 2, 28),
            RecurringExpenseSchedule.dueDateIn(YearMonth.of(2026, 2), 30),
        )
    }

    @Test
    fun `闰年 2 月的 31 号落到 29 号`() {
        assertEquals(
            LocalDate.of(2028, 2, 29),
            RecurringExpenseSchedule.dueDateIn(YearMonth.of(2028, 2), 31),
        )
    }

    @Test
    fun `31 号在普通月份就是 31 号`() {
        assertEquals(
            LocalDate.of(2026, 3, 31),
            RecurringExpenseSchedule.dueDateIn(YearMonth.of(2026, 3), 31),
        )
    }

    @Test
    fun `几号超出区间会被夹住`() {
        assertEquals(1, RecurringExpenseSchedule.clampDayOfMonth(0))
        assertEquals(31, RecurringExpenseSchedule.clampDayOfMonth(99))
        assertEquals(15, RecurringExpenseSchedule.clampDayOfMonth(15))
    }

    @Test
    fun `自然月账期里 31 号的到期日就是当月 31 号`() {
        assertEquals(
            LocalDate.of(2026, 2, 28),
            RecurringExpenseSchedule.dueDateOfCycle("2026-02", 31, naturalMonth),
        )
    }

    // ===== 账期月口径 =====

    @Test
    fun `截止日 15 号时账期 2026-10 覆盖 10-15 到 11-14`() {
        // 11-05 的到期日属于账期 2026-10（因为 11-05 ∈ [10-15, 11-15)）
        assertEquals(
            LocalDate.of(2026, 11, 5),
            RecurringExpenseSchedule.dueDateOfCycle("2026-10", 5, cutoff15),
        )
    }

    @Test
    fun `截止日 15 号时 20 号的到期日落在同一个月`() {
        assertEquals(
            LocalDate.of(2026, 10, 20),
            RecurringExpenseSchedule.dueDateOfCycle("2026-10", 20, cutoff15),
        )
    }

    @Test
    fun `每个账期恰好一个到期日`() {
        // 从 2026-01 连续走 24 个账期：每个账期的到期日互不相同（一个月一个）
        val dueDates = (0..23).map { offset ->
            val ym = YearMonth.of(2026, 1).plusMonths(offset.toLong()).toString()
            RecurringExpenseSchedule.dueDateOfCycle(ym, 5, cutoff15)
        }
        assertEquals("每个账期的到期日必须互不相同", dueDates.size, dueDates.distinct().size)
    }

    @Test
    fun `账期月标签随截止日变化`() {
        // 11-10 在截止日 15 号的口径下属于账期 2026-10（不是自然月 2026-11）
        val policy = cutoff15
        val cycleYm = com.example.personalassistant.feature.finance.domain.BillingCycle
            .yearMonthOf(LocalDate.of(2026, 11, 10), policy, zone)
        assertEquals("2026-10", cycleYm)
    }

    // ===== 生成计划 =====

    @Test
    fun `没到期就不生成`() {
        val expense = expense(dayOfMonth = 5, createdAt = LocalDate.of(2026, 11, 1))
        val plans = RecurringExpenseSchedule.plansFor(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 11, 3),
            zone = zone,
        )
        assertEquals("11-05 还没到，不该有生成计划", 0, plans.size)
    }

    @Test
    fun `到期了且已登记就生成一条`() {
        val expense = expense(dayOfMonth = 5, createdAt = LocalDate.of(2026, 11, 1))
        val plans = RecurringExpenseSchedule.plansFor(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 11, 5),
            zone = zone,
        )
        assertEquals(1, plans.size)
        assertEquals("2026-11", plans.single().cycleYearMonth)
        assertEquals(LocalDate.of(2026, 11, 5), plans.single().dueDate)
    }

    @Test
    fun `登记之前的账期不补记`() {
        // 登记于 11-20，但 11-01 就已经到期了 —— 不该补记那一笔
        val expense = expense(dayOfMonth = 1, createdAt = LocalDate.of(2026, 11, 20))
        val plans = RecurringExpenseSchedule.plansFor(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 11, 25),
            zone = zone,
        )
        assertEquals("登记之前的账期不该补记", 0, plans.size)
    }

    @Test
    fun `水位线之后从下一个账期开始`() {
        val expense = expense(
            dayOfMonth = 1,
            createdAt = LocalDate.of(2026, 1, 1),
            lastGeneratedYearMonth = "2026-10",
        )
        val plans = RecurringExpenseSchedule.plansFor(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 12, 5),
            zone = zone,
        )
        // 水位线 2026-10 → 从 2026-11 开始；11-01 与 12-01 都已到期 → 两个账期都要补
        assertEquals(2, plans.size)
        assertEquals(listOf("2026-11", "2026-12"), plans.map { it.cycleYearMonth })
    }

    @Test
    fun `停用的固定支出没有生成计划`() {
        val expense = expense(dayOfMonth = 1, createdAt = LocalDate.of(2026, 1, 1))
            .copy(enabled = false)
        val plans = RecurringExpenseSchedule.plansFor(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 12, 5),
            zone = zone,
        )
        assertEquals(0, plans.size)
    }

    @Test
    fun `错过一个账期会补记`() {
        // 水位线停在 2026-08，今天已经 12-05 → 9/10/11/12 四个账期都要补
        val expense = expense(
            dayOfMonth = 1,
            createdAt = LocalDate.of(2026, 1, 1),
            lastGeneratedYearMonth = "2026-08",
        )
        val plans = RecurringExpenseSchedule.plansFor(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 12, 5),
            zone = zone,
        )
        assertEquals(4, plans.size)
        assertEquals(
            listOf("2026-09", "2026-10", "2026-11", "2026-12"),
            plans.map { it.cycleYearMonth },
        )
    }

    // ===== 下次生成预览 =====

    @Test
    fun `预览给出下一次生成的账期与日期`() {
        val expense = expense(dayOfMonth = 5, createdAt = LocalDate.of(2026, 11, 1))
        val next = RecurringExpenseSchedule.nextDueDate(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 11, 2),
            zone = zone,
        )
        assertEquals("2026-11" to LocalDate.of(2026, 11, 5), next)
    }

    @Test
    fun `本账期已过期时预览给下一个账期`() {
        val expense = expense(dayOfMonth = 5, createdAt = LocalDate.of(2026, 11, 1))
        val next = RecurringExpenseSchedule.nextDueDate(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 11, 20),
            zone = zone,
        )
        assertEquals("2026-12" to LocalDate.of(2026, 12, 5), next)
    }

    @Test
    fun `停用的固定支出没有预览`() {
        val expense = expense(dayOfMonth = 5, createdAt = LocalDate.of(2026, 11, 1))
            .copy(enabled = false)
        val next = RecurringExpenseSchedule.nextDueDate(
            expense = expense,
            policy = naturalMonth,
            today = LocalDate.of(2026, 11, 2),
            zone = zone,
        )
        assertNull(next)
    }

    // ===== helpers =====

    private fun expense(
        dayOfMonth: Int,
        createdAt: LocalDate,
        lastGeneratedYearMonth: String? = null,
    ): RecurringExpense = RecurringExpense(
        id = 1L,
        accountId = 1L,
        categoryId = 1L,
        name = "房租",
        // Phase 31 3.3：领域模型的金额是**分**（Long）—— 2000 元 = 200000 分。
        // 这条用例只测到期日，金额取多少不影响结论。
        amount = 200000L,
        dayOfMonth = dayOfMonth,
        enabled = true,
        lastGeneratedYearMonth = lastGeneratedYearMonth,
        createdAt = createdAt.atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}
