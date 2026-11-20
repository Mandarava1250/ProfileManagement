package com.example.personalassistant.feature.finance.domain.util

import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 固定支出的**到期日排期**计算（纯函数，无 IO）
 *
 * 放在 domain/util 而不是 presentation / data：
 * - 它要吃 [MonthCutoffPolicy]（账期口径），那是 domain 的概念；
 * - 它是纯计算 → 能在 JVM 单测里逐条断言（不需要 Room、不需要 Android）。
 *
 * ## 核心概念：到期日落在哪个账期
 *
 * 一条固定支出 = 「每月 dayOfMonth 号到期」。到期日属于某个**自然月**，
 * 而自然月的某一天又落在某个**账期月**里（本项目的账期是连续切分的，见 [BillingCycle]）。
 *
 * 举例（截止日 = 15 号，账期 `2026-10` = `[10-15, 11-15)`）：
 *
 * | dayOfMonth | 自然月里的到期日 | 落在哪个账期 |
 * |---|---|---|
 * | 5  | 2026-11-05 | 2026-10（因为 11-05 ∈ [10-15, 11-15)） |
 * | 20 | 2026-10-20 | 2026-10 |
 *
 * 结论：**每个账期恰好一个到期日**（账期长度 28~31 天，到期日也是 28~31 天一次），
 * 所以「同一条固定支出在同一账期月只能生成一笔」天然成立 —— 幂等键就是账期月。
 *
 * ## dayOfMonth 超出当月天数怎么办
 *
 * 31 号在 2 月不存在 → 取**当月最后一天**（2-28 / 2-29）。
 * 用 `YearMonth.atDay()` 直接写 31 会抛异常，所以必须先夹到 `lengthOfMonth()`。
 */
object RecurringExpenseSchedule {

    /** 到期日下限 */
    const val MIN_DAY_OF_MONTH = 1

    /** 到期日上限（一个月最多 31 天） */
    const val MAX_DAY_OF_MONTH = 31

    /**
     * 补算上限：最多往回补多少个账期。
     *
     * 为什么要设上限：极端情况下（设备长期关机 + 账期口径被改过），
     * 循环补账理论上可以无限长；补 120 个账期（10 年）已经远超任何真实需求，
     * 再多就是异常数据，不该让它拖垮每日任务。
     */
    private const val MAX_CATCH_UP_CYCLES = 120

    /** 把用户输入的「几号」夹到合法区间 */
    fun clampDayOfMonth(day: Int): Int = day.coerceIn(MIN_DAY_OF_MONTH, MAX_DAY_OF_MONTH)

    /**
     * 某个**自然月**里的到期日（超出当月天数 → 当月最后一天）
     */
    fun dueDateIn(yearMonth: YearMonth, dayOfMonth: Int): LocalDate =
        yearMonth.atDay(clampDayOfMonth(dayOfMonth).coerceAtMost(yearMonth.lengthOfMonth()))

    /**
     * 某个**账期月**里的到期日
     *
     * 账期区间是左闭右开 `[start, endExclusive)`：
     * - 先试「段起点所在自然月」的到期日，落在区间内就用它；
     * - 否则试「下一个自然月」的到期日；
     * - 都不在（理论上不会发生）就退回区间最后一天，保证一定有结果。
     */
    fun dueDateOfCycle(
        cycleYearMonth: String,
        dayOfMonth: Int,
        policy: MonthCutoffPolicy,
    ): LocalDate {
        val start = BillingCycle.startDateOf(cycleYearMonth, policy)
        val endExclusive = BillingCycle.startDateOf(nextCycle(cycleYearMonth), policy)
        val firstMonth = YearMonth.from(start)
        val inFirstMonth = dueDateIn(firstMonth, dayOfMonth)
        if (!inFirstMonth.isBefore(start) && inFirstMonth.isBefore(endExclusive)) {
            return inFirstMonth
        }
        val inSecondMonth = dueDateIn(firstMonth.plusMonths(1), dayOfMonth)
        if (!inSecondMonth.isBefore(start) && inSecondMonth.isBefore(endExclusive)) {
            return inSecondMonth
        }
        return endExclusive.minusDays(1)
    }

    /** 下一个账期月的标签（"yyyy-MM" → "yyyy-MM"） */
    fun nextCycle(cycleYearMonth: String): String =
        YearMonth.parse(cycleYearMonth).plusMonths(1).toString()

    /**
     * 一条固定支出在 [today] 之前（含）到期、且**尚未生成过**的账期计划
     *
     * @param expense 固定支出（含幂等水位线与登记时间）
     * @param policy 账期口径（月截止日）
     * @param today 今天（本地日期）
     * @param zone 时区（把 [RecurringExpense.createdAt] 的毫秒时间戳换算成日期）
     */
    fun plansFor(
        expense: RecurringExpense,
        policy: MonthCutoffPolicy,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Plan> {
        if (!expense.enabled) return emptyList()

        val createdDate = Instant.ofEpochMilli(expense.createdAt).atZone(zone).toLocalDate()
        // 从「水位线的下一个账期」开始；一次都没生成过就从「登记那天所在的账期」开始
        val startCycle = expense.lastGeneratedYearMonth
            ?.let { nextCycle(it) }
            ?: BillingCycle.yearMonthOf(createdDate, policy, zone)

        val plans = mutableListOf<Plan>()
        var cycle = startCycle
        var guard = 0
        while (guard < MAX_CATCH_UP_CYCLES) {
            guard++
            val dueDate = dueDateOfCycle(cycle, expense.dayOfMonth, policy)
            // 到期日还没到 → 后面更晚的账期也都没到，直接停
            if (dueDate.isAfter(today)) break
            // 登记之前的账期不补记：用户登记时那笔早就过期了，补一笔是凭空造账
            if (!dueDate.isBefore(createdDate)) {
                plans += Plan(
                    expenseId = expense.id,
                    cycleYearMonth = cycle,
                    dueDate = dueDate,
                )
            }
            cycle = nextCycle(cycle)
        }
        return plans
    }

    /**
     * 一条固定支出**下一次**会在哪天生成流水（管理页的「下月预览」用）
     *
     * 口径：当前账期里如果还有没到期的到期日，就用它；
     * 否则用**下一个账期**的到期日。
     *
     * @return (账期月, 到期日)；停用的固定支出返回 null（不会生成）
     */
    fun nextDueDate(
        expense: RecurringExpense,
        policy: MonthCutoffPolicy,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Pair<String, LocalDate>? {
        if (!expense.enabled) return null
        val currentCycle = BillingCycle.yearMonthOf(today, policy, zone)
        val currentDue = dueDateOfCycle(currentCycle, expense.dayOfMonth, policy)
        if (!currentDue.isBefore(today)) return currentCycle to currentDue
        val nextCycle = nextCycle(currentCycle)
        return nextCycle to dueDateOfCycle(nextCycle, expense.dayOfMonth, policy)
    }

    /**
     * 一笔待生成的固定支出流水
     *
     * @param expenseId 固定支出 id
     * @param cycleYearMonth 这笔流水所属的**账期月**（幂等键）
     * @param dueDate 到期日（流水就记在这一天）
     */
    data class Plan(
        val expenseId: Long,
        val cycleYearMonth: String,
        val dueDate: LocalDate,
    )
}
