package com.example.personalassistant.feature.habit.domain.util

import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitCheckIn
import com.example.personalassistant.feature.habit.domain.model.HabitDayCell
import com.example.personalassistant.feature.habit.domain.model.HabitHeatmapCell
import com.example.personalassistant.feature.habit.domain.model.HabitHeatmapWeek
import com.example.personalassistant.feature.habit.domain.model.HabitStats
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType
import com.example.personalassistant.feature.habit.domain.model.StreakUnit
import java.time.LocalDate

/**
 * Phase 23：习惯统计的**纯函数**集合
 *
 * 全部是无 IO、无 Android 依赖的纯计算 —— 这样连续天数 / 月度表 / 热力图
 * 都能用 JVM 单测直接覆盖（不用起 Room，也不用设备）。
 *
 * ## 入参约定
 *
 * 所有 map 的 key 都是「毫秒时间戳」，但内部一律先归一到 [LocalDate] 再做日期运算，
 * 避免夏令时切换那天的 23 / 25 小时把日界算错（见 [HabitDates]）。
 */

/**
 * 目标达成判定（**达标口径**）。
 *
 * ⚠️ Phase 30：连续天数已经统一改成「打卡口径」（见 [computeDailyStreak]），
 * 这里**只**用来回答「够不够目标」—— 今日是否完成（[isTargetMet]）、
 * 月度打卡表的达成色、热力图色阶、每周目标习惯「这周够不够」都走它。
 *
 * 想算「连续多少天没断过」请用 [computeDailyStreak] / [computeLongestStreak]，
 * 别再拿 targetCount 去判连续 —— 那两个函数已经不接 targetCount 了。
 *
 * @param count 该周期内累计次数
 * @param targetCount 目标次数
 */
fun isTargetMet(count: Int, targetCount: Int): Boolean = count >= targetCount

/**
 * 连续打卡天数（当前连续，每日目标习惯用）。
 *
 * ## 口径：打卡（当天有打卡记录且 count > 0 就算一天）
 *
 * Phase 30 之前这里数的是「连续**达成目标**的天数」（count ≥ targetCount）。
 * 用户拍板统一改成**打卡口径** —— 现在它跟 [computeLongestStreak] 完全同口径，
 * 「连续 N 天」和「最长连续 N 天」说的是同一件事，不会再各说各的。
 *
 * ## 为什么不再看 targetCount
 *
 * 「连续」回答的是「**有没有断过**」，而「断没断」的判据是「这一天来没来」，
 * 不是「这一天够不够努力」。
 * 「每日 8 杯」的习惯每天打 1 次卡连着 30 天，用户心里的「连续」就是 30 天；
 * 按达标口径去数会显示 0 天 —— 那其实是另一个指标（够不够目标），
 * 由「今日完成 X / Y」和月度打卡表的达成率承载（见 [isTargetMet]）。
 *
 * ## 语义
 *
 * - **今天还没打卡不算断**：从**昨天**开始往前数 —— 今天还有机会，
 *   提前判「断了」会让用户晚上打卡前一直看着 0。
 * - 中间任意一天没打卡 → 立刻归零（再往前也不续）。
 * - 补卡把中间某天补上后，连续天数会自然重新连起来。
 *
 * @param dayCounts 日期（当天 00:00 毫秒）→ 当天累计次数
 * @param today 今天 00:00 的毫秒时间戳
 */
fun computeDailyStreak(
    dayCounts: Map<Long, Int>,
    today: Long,
): Int {
    val checkInDates = dayCounts.toCheckInDates()
    val todayDate = HabitDates.toLocalDate(today)
    // 今天还没打卡 → 以昨天为终点（今天还有机会）
    var cursor = if (todayDate in checkInDates) todayDate else todayDate.minusDays(1)
    var streak = 0
    while (cursor in checkInDates) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

/**
 * 连续打卡周数（每周目标习惯的当前连续）。
 *
 * ## 口径：连续 N 周，每周至少有一天打过卡
 *
 * Phase 30 之前是「连续 N 周**达成周目标**」（周累计次数 ≥ targetCount）。
 * 改成打卡口径后，每周目标习惯的连续 = 「每一周里都至少来过一次」——
 * 每周 3 次的目标，连续的门槛降成「每周至少 1 次」，跟每日目标习惯
 * 「当天来一次」的心智一致（打卡粒度本来就是一天一条）。
 *
 * ## 判定为什么从「周累计次数」换成「打卡日」
 *
 * 「这一周有没有打卡」直接看「这一周里有没有打卡日」，
 * 而不是看「周累计次数够不够目标」—— 后者是达标口径（[isTargetMet]），
 * 跟「连续没断」不是一个概念。两者混用正是这次要消灭的歧义。
 *
 * ## 语义
 *
 * 本周还没打卡不算断 —— 从**上周**开始数（与 [computeDailyStreak] 的今天宽限同理）。
 *
 * @param dayCounts 日期（当天 00:00 毫秒）→ 当天累计次数
 * @param currentWeekStart 本周周一 00:00 的毫秒时间戳
 */
fun computeWeeklyStreak(
    dayCounts: Map<Long, Int>,
    currentWeekStart: Long,
): Int {
    val checkInWeeks = dayCounts.weeksWithCheckIn()
    val thisWeek = HabitDates.toLocalDate(currentWeekStart)
    // 本周还没打卡 → 以上周为终点（本周还有机会）
    var cursor = if (thisWeek in checkInWeeks) thisWeek else thisWeek.minusWeeks(1)
    var streak = 0
    while (cursor in checkInWeeks) {
        streak++
        cursor = cursor.minusWeeks(1)
    }
    return streak
}

/**
 * 历史最长连续纪录（打卡口径）。
 *
 * 把所有打卡日按日期升序排掉空日，切成若干「连续段」
 * （相邻两天日期差恰好 1 天的区间），取最长的一段的长度。
 *
 * ## 口径跟 [computeDailyStreak] 完全一致
 *
 * Phase 30 之前这里（打卡口径）和「当前连续」（达标口径）是两套算法，
 * 用户会看到「连续 1 天」和「最长连续 30 天」这种互相打架的数字。
 * 现在「当前连续」也改成打卡口径了 —— 两者判据相同（当天 count > 0），
 * 所以当前那段同时也就是最长纪录的一段。
 *
 * ## 为什么「当前连续」本身也算一段
 *
 * 用户今天正在连着第 30 天时，这一段就是当前连续 —— 它必须能刷新纪录，
 * 否则用户明明正在创造纪录却看不到数字变大。
 * 实现上把当前段一起取 max（[computeDailyStreak] 算出来的那段），
 * 把这条口径明明白白写进代码，而不是靠「它碰巧也在历史各段里」这种隐式保证。
 *
 * ## 为什么按「天」而不是按「周」
 *
 * 每周 N 次的习惯，打卡粒度仍然是「天」—— 记录本来就是一天一条，
 * 不因为目标是每周的就改成按周算（否则「每周 3 次」的习惯没法说「连着多少天」）。
 * 所以每周目标习惯的 [HabitStats.streak] 是周数（每周至少一天打卡），
 * 而这里的纪录是天数 —— 判据相同，单位不同。
 *
 * @param dayCounts **全部历史**的 日期 → 当天累计次数
 *   （不能只给一年的时间窗 —— 纪录被窗口截断就变成了「今年的最长」）
 * @param today 今天 00:00 的毫秒时间戳
 */
fun computeLongestStreak(
    dayCounts: Map<Long, Int>,
    today: Long,
): Int {
    val dates = dayCounts.toCheckInDates().sorted()
    var longest = 0
    var run = 0
    var previous: LocalDate? = null
    for (date in dates) {
        // 与前一天恰好差 1 天才接得上，否则另起一段
        run = if (previous != null && previous.plusDays(1) == date) run + 1 else 1
        if (run > longest) longest = run
        previous = date
    }
    // 当前连续本身也算一段（当前连续 = 打卡口径，跟这里同判据）
    return maxOf(longest, computeDailyStreak(dayCounts, today))
}

/**
 * 按周聚合：周一 00:00 → 该周累计次数。
 */
fun aggregateByWeek(dayCounts: Map<Long, Int>): Map<Long, Int> {
    val result = mutableMapOf<Long, Int>()
    dayCounts.forEach { (millis, count) ->
        val weekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(millis))
        result[weekStart] = (result[weekStart] ?: 0) + count
    }
    return result
}

/**
 * 月度打卡表：某年某月的**每一天**一格。
 *
 * 没打卡的日子也要占一格（count = 0）—— 月视图要的是完整日历，
 * 不是只列有记录的日子（那样用户看不出「哪天漏了」）。
 *
 * @param weekly true = 每周 N 次的目标（判定按「所在周累计」）；false = 每日 N 次（按当天）
 */
fun buildMonthGrid(
    year: Int,
    month: Int,
    dayCounts: Map<Long, Int>,
    targetCount: Int,
    weekly: Boolean = false,
): List<HabitDayCell> {
    val byDate = dayCounts.toLocalDateCounts()
    val weekTotals = aggregateByWeek(dayCounts).toLocalDateCounts()
    val first = LocalDate.of(year, month, 1)
    val days = first.lengthOfMonth()
    return (1..days).map { day ->
        val date = first.withDayOfMonth(day)
        val count = byDate[date] ?: 0
        HabitDayCell(
            date = HabitDates.startOfDayMillis(date),
            count = count,
            isMet = metFlag(date, count, weekTotals, targetCount, weekly),
        )
    }
}

/**
 * 年度热力图：按「周」切分，每格一天。
 *
 * 首尾会对齐到完整周（从 1 月 1 日所在周的周一开始，到 12 月 31 日所在周的周日结束），
 * 这样每一列的高度一致 —— 跟 GitHub 贡献图是同一套排布。
 */
fun buildYearHeatmap(
    year: Int,
    dayCounts: Map<Long, Int>,
    targetCount: Int,
    weekly: Boolean = false,
): List<HabitHeatmapWeek> {
    val byDate = dayCounts.toLocalDateCounts()
    val weekTotals = aggregateByWeek(dayCounts).toLocalDateCounts()
    val firstDay = LocalDate.of(year, 1, 1)
    val lastDay = LocalDate.of(year, 12, 31)
    var cursor = HabitDates.mondayOf(firstDay)
    val end = HabitDates.mondayOf(lastDay).plusDays(6)
    val weeks = mutableListOf<HabitHeatmapWeek>()
    while (!cursor.isAfter(end)) {
        val cells = (0..6).map { offset ->
            val date = cursor.plusDays(offset.toLong())
            val count = byDate[date] ?: 0
            val met = metFlag(date, count, weekTotals, targetCount, weekly)
            HabitHeatmapCell(
                date = HabitDates.startOfDayMillis(date),
                count = count,
                level = heatmapLevel(count, targetCount, met),
            )
        }
        weeks += HabitHeatmapWeek(
            weekStart = HabitDates.startOfDayMillis(cursor),
            cells = cells,
        )
        cursor = cursor.plusWeeks(1)
    }
    return weeks
}

/**
 * 热力图色阶：0 = 没打卡，4 = 达成目标，1~3 = 部分完成。
 */
fun heatmapLevel(count: Int, targetCount: Int, met: Boolean): Int {
    if (count <= 0) return 0
    if (met) return 4
    val target = targetCount.coerceAtLeast(1)
    return ((count * 3f) / target).toInt().coerceIn(1, 3)
}

/**
 * 把「习惯 + 打卡记录」组装成统计结果（纯函数，方便单测）。
 *
 * @param habit 习惯定义
 * @param checkIns 该习惯在**显示窗口**内的打卡记录（月度表 / 热力图用）
 * @param allCheckIns 该习惯的**全部历史**打卡记录（最长连续纪录用）
 *   —— 纪录不能被年份窗口截断，否则就变成了「今年的最长」而不是「历史最长」
 * @param year 月度表 / 热力图显示的年份
 * @param month 月度表显示的月份（1..12）
 * @param today 今天 00:00 的毫秒时间戳
 */
fun buildHabitStats(
    habit: Habit,
    checkIns: List<HabitCheckIn>,
    allCheckIns: List<HabitCheckIn>,
    year: Int,
    month: Int,
    today: Long,
): HabitStats {
    val dayCounts = checkIns.associate { it.date to it.count }
    val allDayCounts = allCheckIns.associate { it.date to it.count }
    val weekly = habit.targetType == HabitTargetType.WEEKLY
    // streak 一律是「打卡口径」：
    // - 每日目标习惯 → 连续打卡的天数
    // - 每周目标习惯 → 连续「每周至少有一天打卡」的周数
    val streak = if (weekly) {
        computeWeeklyStreak(
            dayCounts = dayCounts,
            currentWeekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(today)),
        )
    } else if (habit.scheduleDays != 0 || habit.targetType == HabitTargetType.INTERVAL) {
        computeScheduledStreak(dayCounts, today, habit)
    } else {
        computeDailyStreak(dayCounts, today)
    }
    val todayCount = dayCounts[today] ?: 0
    return HabitStats(
        habit = habit,
        streak = streak,
        streakUnit = if (weekly) StreakUnit.WEEK else StreakUnit.DAY,
        longestStreak = computeLongestStreak(allDayCounts, today),
        todayCount = todayCount,
        todayMet = isTargetMet(todayCount, habit.targetCount),
        monthCells = buildMonthGrid(year, month, dayCounts, habit.targetCount, weekly),
        heatmapWeeks = buildYearHeatmap(year, dayCounts, habit.targetCount, weekly),
    )
}

/** 按星期 / 间隔排的习惯只数「应打卡日」，休息日不会把连续打断。 */
private fun computeScheduledStreak(
    dayCounts: Map<Long, Int>,
    today: Long,
    habit: Habit,
): Int {
    val checkInDates = dayCounts.toCheckInDates()
    val todayDate = HabitDates.toLocalDate(today)
    val start = HabitDates.toLocalDate(habit.startDate ?: habit.createdAt)
    fun isDue(date: LocalDate): Boolean =
        !date.isBefore(start) && habit.isScheduledOn(HabitDates.startOfDayMillis(date))
    fun previousDue(date: LocalDate): LocalDate? {
        var cursor = date.minusDays(1)
        while (!cursor.isBefore(start)) {
            if (isDue(cursor)) return cursor
            cursor = cursor.minusDays(1)
        }
        return null
    }

    var cursor: LocalDate? = todayDate
    if (cursor != null && !isDue(cursor)) cursor = previousDue(cursor)
    if (cursor != null && cursor !in checkInDates) cursor = previousDue(cursor)
    var streak = 0
    while (cursor != null && cursor in checkInDates) {
        streak++
        cursor = previousDue(cursor)
    }
    return streak
}

/**
 * 某一天是否达标。
 *
 * 每周目标时看**所在周的累计**（一周里任何一天凑够就算这周达成，
 * 于是那一周的所有格子都会亮 —— 和「这周还差 2 次」的心智一致）。
 */
private fun metFlag(
    date: LocalDate,
    count: Int,
    weekTotals: Map<LocalDate, Int>,
    targetCount: Int,
    weekly: Boolean,
): Boolean = if (weekly) {
    isTargetMet(weekTotals[HabitDates.mondayOf(date)] ?: 0, targetCount)
} else {
    isTargetMet(count, targetCount)
}

/** 把「毫秒 → 次数」的映射按本地日期归一 */
private fun Map<Long, Int>.toLocalDateCounts(): Map<LocalDate, Int> =
    entries.associate { HabitDates.toLocalDate(it.key) to it.value }

/**
 * 打卡日的日期集合（count > 0 的日子）。
 *
 * count = 0 的行在 DAO 里减到 0 时会被删掉，但备份导入可能留下这种行 ——
 * 统一按「这天没打卡」处理，否则会算出一个「打过卡但次数是 0」的假连续段。
 */
private fun Map<Long, Int>.toCheckInDates(): Set<LocalDate> =
    entries
        .filter { it.value > 0 }
        .map { HabitDates.toLocalDate(it.key) }
        .toSet()

/**
 * 至少有一天打过卡的周（用该周的周一表示）。
 *
 * 每周目标习惯的连续判据：「这一周里有没有打卡日」——
 * 直接从打卡日推周，而不是看周累计次数（那是达标口径）。
 */
private fun Map<Long, Int>.weeksWithCheckIn(): Set<LocalDate> =
    toCheckInDates().map { HabitDates.mondayOf(it) }.toSet()
