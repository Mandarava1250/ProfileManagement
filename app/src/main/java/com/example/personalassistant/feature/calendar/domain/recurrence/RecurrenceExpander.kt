package com.example.personalassistant.feature.calendar.domain.recurrence

import java.time.LocalDate
import java.time.YearMonth

/**
 * Phase 8 Sub-step 9 Step 3：把 [RecurrenceRule] 展开成「具体发生日期」的结果
 *
 * 涟宝备注：[date] 是发生日期，[isRecurring] 标记该 occurrence 是规则展开出来的（true）
 * 还是首次发生（false），方便后续 UI 区分「原事件」与「重复 occurrence」。
 */
data class EventOccurrence(
    val date: LocalDate,
    val isRecurring: Boolean,
)

/**
 * Phase 8 Sub-step 9 Step 3：RRULE 展开器（核心算法）
 *
 * ## 用法
 * ```
 * val rule = RecurrenceRule.fromRfcString("FREQ=WEEKLY;BYDAY=MO,WE")
 * val firstDate = LocalDate.of(2026, 9, 7) // 首次发生
 * val occurrences = RecurrenceExpander.expand(firstDate, rule, LocalDate.of(2026, 12, 31))
 * ```
 *
 * ## Phase 31：算法改成「按频率周期」展开
 *
 * 以前是「从锚点开始一天一天往后爬 + 用 BYxxx 过滤」，那套写法有三个硬伤：
 *
 * 1. **INTERVAL 会被 BYxxx 吃掉**：`FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE`
 *    以前会命中**每一个**周一 / 周三（间隔形同虚设）。
 *    现在按 RFC 5545：锚点所在周 = 第 0 周，每 `interval` 周命中一次，
 *    `BYDAY` 列的是**该周期内**的星期几。
 * 2. **月末漂移**：以前 `plusMonths` 从「上一次命中的那天」推进，
 *    1/31 → 2/28 → 3/28 → …… 之后就再也回不到 31 号。
 *    现在月份**始终从锚点推**（anchor + N×interval 个月），
 *    day-of-month 用**锚点**的；某个月没有这一天就**跳过那个月**。
 * 3. **BYSETPOS 的候选集范围错了**：以前固定在「月内」取候选，
 *    所以 `FREQ=YEARLY;BYDAY=FR;BYSETPOS=-1` 每年会冒出 12 个「当月最后一个周五」。
 *    现在候选集按 FREQ 的周期构造：DAILY=天、WEEKLY=周、MONTHLY=月、YEARLY=**年**。
 *
 * ## Phase 31：EXDATE
 *
 * 展开完成后按 [RecurrenceRule.exDates] 过滤掉被排除的发生日。
 *
 * ⚠️ **顺序**很关键（RFC 5545 §3.8.5.1）：COUNT 作用于 **recurrence set**，
 * EXDATE 在这**之后**才剔除 —— 所以**被排除的那一次照样占 COUNT 的名额**，
 * 排除不会让第 4 次补进来：
 *
 * ```
 * set（COUNT=3）      = 9/7、9/14、9/21
 * EXDATE=9/14 剔除后  = 9/7、9/21      ← 实际只出现 2 次
 * ```
 *
 * 可见次数 = COUNT − 被排除的次数（落在窗口外的不算）。
 *
 * ## 设计取舍
 * - **不展开到 [LocalDate.now()]，而是 [rangeEnd]**：让调用方控制时间窗，避免无界展开
 * - **BYxxx 优先于自然步进**：RFC 5545 标准是先生成 set 再按 BYxxx 过滤，
 *   本实现在**周期内**生成候选集再按 BYxxx 过滤
 * - **byMonthDay=-1 → 当月最后一天**：用 [LocalDate.lengthOfMonth] 计算
 * - **byDayOrdinals × byDay**：支持「第 3 个周一」「倒数第 1 个周五」等
 *
 * ## 算法
 * 1. 锚点（DTSTART）所在周期 = 第 0 个周期
 * 2. 每个周期按 FREQ 生成候选日集合（DAILY=1 天 / WEEKLY=1 周 / MONTHLY=1 月 / YEARLY=1 年）
 * 3. 候选集内按 BYSETPOS 取位置（正数=第 n 个，负数=倒数第 n 个）
 * 4. 丢掉早于锚点的日期；累计 COUNT；到 UNTIL / COUNT / 窗口末尾就停
 * 5. 最后按 exDates 剔除
 */
object RecurrenceExpander {

    /** 安全上限：没有 COUNT 时最多返回多少个 occurrence（防止无界展开） */
    private const val MAX_OCCURRENCES = 366

    /** 安全上限：最多扫描多少个周期（防止规则永远命中不了时死循环） */
    private const val MAX_PERIODS = 20_000

    /**
     * 从锚点展开到 [rangeEnd]（含）。
     *
     * 没有 COUNT 时最多返回 [MAX_OCCURRENCES] 个 —— 这是安全上限，不是语义。
     */
    fun expand(
        start: LocalDate,
        rule: RecurrenceRule,
        rangeEnd: LocalDate,
    ): List<LocalDate> = expandInternal(start, rule, start, rangeEnd, MAX_OCCURRENCES)

    /**
     * Phase 31：展开**指定窗口**内的 occurrence（查询层用）。
     *
     * 与 [expand] 的区别：
     * - 窗口可以不在锚点之后（`rangeStart` 晚于锚点也行）
     * - 窗口之前的 occurrence **照样计入 COUNT**（COUNT 语义是「从头数」）
     * - 没有 COUNT 时**不受 [MAX_OCCURRENCES] 限制**（否则锚点在两年前的事件
     *   展开到今天就会被截断，用户看到「后面几个月全没了」）
     */
    fun expandInRange(
        anchor: LocalDate,
        rule: RecurrenceRule,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
    ): List<LocalDate> = expandInternal(anchor, rule, rangeStart, rangeEnd, null)

    /**
     * 把 [EventOccurrence] 列表（带首次 + 重复）输出：
     * - 首次（first）标记为 isRecurring=false
     * - 其余标记为 isRecurring=true
     */
    fun expandOccurrences(
        start: LocalDate,
        rule: RecurrenceRule,
        rangeEnd: LocalDate,
    ): List<EventOccurrence> {
        val dates = expand(start, rule, rangeEnd)
        return dates.mapIndexed { index, date ->
            EventOccurrence(date = date, isRecurring = index > 0)
        }
    }

    /**
     * 展开核心。
     *
     * @param anchor 锚点（DTSTART）
     * @param rangeStart 收集窗口的起点（窗口之前的 occurrence 只计数、不收集）
     * @param rangeEnd 收集窗口的终点（含）
     * @param maxOccurrences 硬上限（null = 不限，仅受 COUNT / UNTIL / 窗口约束）
     */
    private fun expandInternal(
        anchor: LocalDate,
        rule: RecurrenceRule,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        maxOccurrences: Int?,
    ): List<LocalDate> {
        if (rangeEnd.isBefore(rangeStart)) return emptyList()
        if (rule.until != null && anchor.isAfter(rule.until)) return emptyList()

        val results = mutableListOf<LocalDate>()
        val hardCap = rule.count ?: maxOccurrences
        var occurrenceCount = 0
        var periodIndex = 0
        var stop = false

        while (!stop && periodIndex < MAX_PERIODS) {
            val periodStart = periodStart(anchor, rule, periodIndex)
            // 周期整体越过了窗口 → 后面不会再有命中
            if (periodIndex > 0 && periodStart.isAfter(rangeEnd)) break

            val candidates = applySetPos(candidatesInPeriod(anchor, rule, periodIndex), rule)
            for (candidate in candidates) {
                // 锚点之前的日子不存在（不算 occurrence，也不占 COUNT）
                if (candidate.isBefore(anchor)) continue
                if (rule.until != null && candidate.isAfter(rule.until)) {
                    stop = true
                    break
                }
                if (candidate.isAfter(rangeEnd)) {
                    stop = true
                    break
                }
                occurrenceCount++
                if (hardCap != null && occurrenceCount > hardCap) {
                    stop = true
                    break
                }
                if (!candidate.isBefore(rangeStart)) results.add(candidate)
            }
            periodIndex++
        }

        // Phase 31：EXDATE —— 被排除的日子从结果里剔掉
        //
        // 为什么放在**最后**而不是在收集时就跳过：
        // COUNT 是对 **recurrence set** 说的（RFC 5545 §3.8.5.1），EXDATE 在其后剔除。
        // 如果在收集时就跳过被排除的日子，那被排除的那一次就**不占 COUNT 名额**了 ——
        // 「共 3 次」会变成「补进来第 4 次」，用户看到的是「说好 3 次，结果排了 4 次」。
        // 所以这里先按 COUNT 收满，再统一剔除。
        if (rule.exDates.isEmpty()) return results
        return results.filterNot { it in rule.exDates }
    }

    /**
     * 第 [index] 个周期的**第一天**。
     *
     * 关键点：月 / 年**始终从锚点推**（anchor + N × interval），
     * 不是从「上一次命中的那天」推 —— 后者会让 1/31 → 2/28 → 3/28 越漂越远。
     */
    private fun periodStart(anchor: LocalDate, rule: RecurrenceRule, index: Int): LocalDate =
        when (rule.freq) {
            RecurrenceFreq.DAILY -> anchor.plusDays(index.toLong() * rule.interval)
            // WEEKLY：以 wkst 划周，锚点所在周 = 第 0 周
            RecurrenceFreq.WEEKLY ->
                startOfWeek(anchor, rule.wkst).plusWeeks(index.toLong() * rule.interval)
            RecurrenceFreq.MONTHLY ->
                anchor.plusMonths(index.toLong() * rule.interval).withDayOfMonth(1)
            RecurrenceFreq.YEARLY ->
                LocalDate.of(anchor.year + index * rule.interval, 1, 1)
        }

    /**
     * 一个周期内的候选日集合（已按 BYMONTH / BYMONTHDAY / BYDAY 过滤，**未**套 BYSETPOS）。
     */
    private fun candidatesInPeriod(
        anchor: LocalDate,
        rule: RecurrenceRule,
        index: Int,
    ): List<LocalDate> {
        val periodStart = periodStart(anchor, rule, index)
        return when (rule.freq) {
            RecurrenceFreq.DAILY -> dailyCandidates(rule, periodStart)
            RecurrenceFreq.WEEKLY -> weeklyCandidates(anchor, rule, periodStart)
            RecurrenceFreq.MONTHLY -> monthlyCandidates(anchor, rule, periodStart)
            RecurrenceFreq.YEARLY -> yearlyCandidates(anchor, rule, periodStart)
        }
    }

    /** DAILY：周期 = 1 天；BYMONTH / BYMONTHDAY / BYDAY 都是**限制** */
    private fun dailyCandidates(rule: RecurrenceRule, day: LocalDate): List<LocalDate> {
        if (rule.byMonth.isNotEmpty() && day.monthValue !in rule.byMonth) return emptyList()
        if (rule.byMonthDay.isNotEmpty() && !matchesMonthDay(day, rule.byMonthDay)) return emptyList()
        if (rule.byDay.isNotEmpty() && rule.byDay.none { it.dayOfWeek == day.dayOfWeek }) return emptyList()
        return listOf(day)
    }

    /** WEEKLY：周期 = 1 周（wkst 划定）；BYDAY 在周内**展开** */
    private fun weeklyCandidates(
        anchor: LocalDate,
        rule: RecurrenceRule,
        weekStart: LocalDate,
    ): List<LocalDate> {
        val week = (0..6).map { weekStart.plusDays(it.toLong()) }
        val picked = if (rule.byDay.isNotEmpty()) {
            week.filter { day -> rule.byDay.any { it.dayOfWeek == day.dayOfWeek } }
        } else {
            // 没有 BYDAY → 每周同一天（锚点的星期几）
            week.filter { it.dayOfWeek == anchor.dayOfWeek }
        }
        return picked.filter { matchesLimits(it, rule) }
    }

    /** MONTHLY：周期 = 1 月；BYMONTHDAY / BYDAY 在月内**展开** */
    private fun monthlyCandidates(
        anchor: LocalDate,
        rule: RecurrenceRule,
        monthStart: LocalDate,
    ): List<LocalDate> {
        if (rule.byMonth.isNotEmpty() && monthStart.monthValue !in rule.byMonth) return emptyList()
        val days = daysOfMonth(monthStart.year, monthStart.monthValue)

        if (rule.byDay.isNotEmpty()) {
            val picked = mutableListOf<LocalDate>()
            for (weekDay in rule.byDay.sortedBy { it.ordinal }) {
                val same = days.filter { it.dayOfWeek == weekDay.dayOfWeek }
                val ordinal = rule.byDayOrdinals[weekDay]
                if (ordinal == null) {
                    // 没有序号 → 该月的所有这个星期几
                    picked.addAll(same)
                } else {
                    // 有序号 → 「当月第 n 个」（负数 = 倒数第 n 个）
                    nthWithin(same, ordinal)?.let { picked.add(it) }
                }
            }
            picked.sort()
            return picked.filter { rule.byMonthDay.isEmpty() || matchesMonthDay(it, rule.byMonthDay) }
        }

        if (rule.byMonthDay.isNotEmpty()) {
            return days.filter { matchesMonthDay(it, rule.byMonthDay) }
        }

        // 没有任何 BY 约束 → 用锚点的 day-of-month；该月没有这一天就**跳过该月**
        val lengthOfMonth = monthStart.lengthOfMonth()
        if (anchor.dayOfMonth > lengthOfMonth) return emptyList()
        return listOf(monthStart.withDayOfMonth(anchor.dayOfMonth))
    }

    /** YEARLY：周期 = 1 年；BYMONTH / BYMONTHDAY / BYDAY 在年内**展开** */
    private fun yearlyCandidates(
        anchor: LocalDate,
        rule: RecurrenceRule,
        yearStart: LocalDate,
    ): List<LocalDate> {
        val year = yearStart.year
        val scopeMonths = if (rule.byMonth.isNotEmpty()) rule.byMonth.sorted() else (1..12).toList()

        if (rule.byDay.isNotEmpty()) {
            val picked = mutableListOf<LocalDate>()
            for (weekDay in rule.byDay.sortedBy { it.ordinal }) {
                val ordinal = rule.byDayOrdinals[weekDay]
                if (rule.byMonth.isNotEmpty()) {
                    // 指定了月份 → 序号在「月内」计（RFC 禁止这个组合，按民间约定处理）
                    for (month in scopeMonths) {
                        val same = daysOfMonth(year, month).filter { it.dayOfWeek == weekDay.dayOfWeek }
                        if (ordinal == null) picked.addAll(same) else nthWithin(same, ordinal)?.let { picked.add(it) }
                    }
                } else {
                    // 没指定月份 → 序号在「年内」计
                    val same = scopeMonths
                        .flatMap { daysOfMonth(year, it) }
                        .filter { it.dayOfWeek == weekDay.dayOfWeek }
                    if (ordinal == null) picked.addAll(same) else nthWithin(same, ordinal)?.let { picked.add(it) }
                }
            }
            val distinct = picked.distinct().sorted()
            return distinct.filter { rule.byMonthDay.isEmpty() || matchesMonthDay(it, rule.byMonthDay) }
        }

        if (rule.byMonthDay.isNotEmpty()) {
            return scopeMonths
                .flatMap { daysOfMonth(year, it) }
                .filter { matchesMonthDay(it, rule.byMonthDay) }
        }

        // 没有任何 BY 约束 → 用锚点的 month-day；该年没有这一天（如平年的 2/29）就跳过该年
        val targetMonths = if (rule.byMonth.isNotEmpty()) scopeMonths else listOf(anchor.monthValue)
        return targetMonths.mapNotNull { month ->
            val lengthOfMonth = YearMonth.of(year, month).lengthOfMonth()
            if (anchor.dayOfMonth > lengthOfMonth) null else LocalDate.of(year, month, anchor.dayOfMonth)
        }
    }

    /**
     * BYSETPOS：在**周期内**的候选集里取位置。
     *
     * - 正数 = 第 n 个（1 起）
     * - 负数 = 倒数第 n 个（-1 = 最后一个）
     */
    private fun applySetPos(candidates: List<LocalDate>, rule: RecurrenceRule): List<LocalDate> {
        if (rule.bySetPos.isEmpty()) return candidates
        val picked = mutableListOf<LocalDate>()
        for (pos in rule.bySetPos.sorted()) {
            nthWithin(candidates, pos)?.let { picked.add(it) }
        }
        return picked.distinct().sorted()
    }

    /** 取第 n 个（正数）或倒数第 n 个（负数）；越界返回 null */
    private fun nthWithin(days: List<LocalDate>, ordinal: Int): LocalDate? {
        if (days.isEmpty()) return null
        return if (ordinal > 0) {
            if (ordinal <= days.size) days[ordinal - 1] else null
        } else {
            val index = days.size + ordinal
            if (index in days.indices) days[index] else null
        }
    }

    /** BYMONTH / BYMONTHDAY 这类「限制」判定 */
    private fun matchesLimits(date: LocalDate, rule: RecurrenceRule): Boolean {
        if (rule.byMonth.isNotEmpty() && date.monthValue !in rule.byMonth) return false
        if (rule.byMonthDay.isNotEmpty() && !matchesMonthDay(date, rule.byMonthDay)) return false
        return true
    }

    /** BYMONTHDAY 判定（负数 = 从月末倒数，-1 = 当月最后一天） */
    private fun matchesMonthDay(date: LocalDate, byMonthDay: Set<Int>): Boolean {
        val lastDay = date.lengthOfMonth()
        return byMonthDay.any { monthDay ->
            if (monthDay > 0) date.dayOfMonth == monthDay else date.dayOfMonth == lastDay + 1 + monthDay
        }
    }

    /** 以 [wkst] 为周起点的「本周第一天」 */
    private fun startOfWeek(date: LocalDate, wkst: WeekDay): LocalDate {
        val diff = Math.floorMod(date.dayOfWeek.value - wkst.dayOfWeek.value, 7)
        return date.minusDays(diff.toLong())
    }

    /** 某年某月的所有日子 */
    private fun daysOfMonth(year: Int, month: Int): List<LocalDate> {
        val length = YearMonth.of(year, month).lengthOfMonth()
        return (1..length).map { LocalDate.of(year, month, it) }
    }
}
