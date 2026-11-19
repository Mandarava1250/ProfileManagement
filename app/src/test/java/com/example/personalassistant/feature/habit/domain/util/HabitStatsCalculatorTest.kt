package com.example.personalassistant.feature.habit.domain.util

import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitCheckIn
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 23：习惯统计纯函数的 JVM 单测
 *
 * 覆盖：
 * - 连续天数（今天还没打卡从昨天续算 / 中间断掉要重置 / 补卡后重新连上）
 * - 每日 N 次目标的达成判定
 * - 每周目标习惯的连续周数
 * - 月度打卡表 / 年度热力图的形状与内容
 * - Phase 30：历史最长连续纪录（打卡口径）
 *
 * ⚠️ Phase 30：「连续天数」的口径从「连续**达标**」改成「连续**打卡**」
 * （用户拍板）—— 当天有打卡记录（count > 0）就算一天，不看有没有凑够目标。
 * 「达标」的信息由 isTargetMet 那条线承载（今日是否完成 / 月表达成色）。
 */
class HabitStatsCalculatorTest {

    // ===== 测试夹具 =====

    /** 固定「今天」= 2024-05-15，避免用例随运行日期漂移 */
    private val today: Long = millis(2024, 5, 15)

    private fun millis(year: Int, month: Int, day: Int): Long =
        HabitDates.startOfDayMillis(LocalDate.of(year, month, day))

    private fun habit(
        targetType: HabitTargetType = HabitTargetType.DAILY,
        targetCount: Int = 1,
    ) = Habit(
        id = 1L,
        name = "喝水",
        targetType = targetType,
        targetCount = targetCount,
    )

    private fun checkIns(vararg pairs: Pair<Long, Int>): List<HabitCheckIn> =
        pairs.map { (date, count) ->
            HabitCheckIn(habitId = 1L, date = date, count = count)
        }

    // ===== 目标达成判定 =====

    @Test
    fun `每日 N 次目标 - 次数不够不算达成`() {
        assertFalse(isTargetMet(count = 2, targetCount = 3))
    }

    @Test
    fun `每日 N 次目标 - 次数够了算达成`() {
        assertTrue(isTargetMet(count = 3, targetCount = 3))
        assertTrue(isTargetMet(count = 4, targetCount = 3))
    }

    // ===== 连续天数（打卡口径） =====
    //
    // Phase 30：连续天数从「连续达标」改成「连续打卡」——
    // 当天有打卡记录（count > 0）就算一天，不看有没有凑够目标。

    @Test
    fun `连续天数 - 连续三天都打卡就是 3 天`() {
        val counts = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 13) to 1,
        )
        assertEquals(3, computeDailyStreak(counts, today))
    }

    @Test
    fun `连续天数 - 中间断掉要重置`() {
        // 今天打卡、昨天打卡、前天没打卡 → 只能数到 2，前天的记录不能续上
        val counts = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 14) to 1,
            // 5-13 缺勤
        )
        assertEquals(2, computeDailyStreak(counts, today))
    }

    @Test
    fun `连续天数 - 今天还没打卡时从昨天续算`() {
        // 今天还没打卡不算断 —— 今天还有机会打卡
        val counts = mapOf(
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 13) to 1,
        )
        assertEquals(2, computeDailyStreak(counts, today))
    }

    @Test
    fun `连续天数 - 今天和昨天都没打卡就是 0`() {
        assertEquals(0, computeDailyStreak(emptyMap(), today))
    }

    @Test
    fun `连续天数 - 补卡把断掉的那天补上后重新连起来`() {
        val before = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 12) to 1,
        )
        // 补卡前：5-14 缺勤 → 只数到 1
        assertEquals(1, computeDailyStreak(before, today))

        // 补上 5-14 之后：5-15 → 5-14 → 5-13 → 5-12 重新连成 4 天
        val after = before + (millis(2024, 5, 14) to 1)
        assertEquals(4, computeDailyStreak(after, today))
    }

    @Test
    fun `连续天数 - 次数不够的那天也算打卡`() {
        // Phase 30 核心：目标是每天 2 次，5-14 只打了 1 次 —— 打了卡就算一天，
        // 连续不该在这里断掉（旧口径下这里断言的是 1）。
        val counts = mapOf(
            millis(2024, 5, 15) to 2,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 13) to 2,
        )
        assertEquals(3, computeDailyStreak(counts, today))
    }

    // ===== 每周目标（打卡口径：每周至少有一天打卡） =====

    @Test
    fun `每周目标习惯 - 连续周数按每周至少一天打卡数`() {
        val weekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(today))
        // 本周 / 上周 / 上上周，每周各打一次卡（都够不到「每周 3 次」的目标）
        val days = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 6) to 1,
            millis(2024, 4, 29) to 1,
        )
        assertEquals(3, computeWeeklyStreak(days, weekStart))
    }

    @Test
    fun `每周目标习惯 - 本周还没打卡时从上周续算`() {
        val weekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(today))
        val days = mapOf(
            // 本周没记录
            millis(2024, 5, 6) to 1,
            millis(2024, 4, 29) to 1,
        )
        assertEquals(2, computeWeeklyStreak(days, weekStart))
    }

    @Test
    fun `每周目标习惯 - 某周完全没打卡就断开`() {
        val weekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(today))
        val days = mapOf(
            millis(2024, 5, 15) to 1, // 本周
            // 上周（5-06 ~ 5-12）完全没打卡 → 断在这里
            millis(2024, 4, 29) to 1, // 上上周
        )
        assertEquals(1, computeWeeklyStreak(days, weekStart))
    }

    // ===== 月度打卡表 =====

    @Test
    fun `月度打卡表 - 当月每一天都有一格 没打卡的日子是 0`() {
        val cells = buildMonthGrid(
            year = 2024,
            month = 5,
            dayCounts = mapOf(millis(2024, 5, 15) to 1),
            targetCount = 1,
        )
        assertEquals(31, cells.size)
        val fifteenth = cells.first { it.date == millis(2024, 5, 15) }
        assertEquals(1, fifteenth.count)
        assertTrue(fifteenth.isMet)
        val first = cells.first { it.date == millis(2024, 5, 1) }
        assertEquals(0, first.count)
        assertFalse(first.isMet)
    }

    @Test
    fun `月度打卡表 - 二月按当年实际天数算`() {
        val cells = buildMonthGrid(year = 2024, month = 2, dayCounts = emptyMap(), targetCount = 1)
        assertEquals(29, cells.size) // 2024 是闰年
    }

    // ===== 年度热力图 =====

    @Test
    fun `年度热力图 - 按周切分 每周固定 7 格`() {
        val weeks = buildYearHeatmap(year = 2024, dayCounts = emptyMap(), targetCount = 1)
        assertTrue(weeks.size in 52..54)
        assertTrue(weeks.all { it.cells.size == 7 })
    }

    @Test
    fun `热力图色阶 - 没打卡是 0 达成目标是 4`() {
        assertEquals(0, heatmapLevel(count = 0, targetCount = 1, met = false))
        assertEquals(4, heatmapLevel(count = 1, targetCount = 1, met = true))
        val partial = heatmapLevel(count = 1, targetCount = 4, met = false)
        assertTrue(partial in 1..3)
    }

    // ===== 组装 =====

    @Test
    fun `统计组装 - 连续天数 今日次数与达标状态都对得上`() {
        val stats = buildHabitStats(
            habit = habit(targetCount = 2),
            checkIns = checkIns(
                millis(2024, 5, 15) to 2,
                millis(2024, 5, 14) to 2,
            ),
            allCheckIns = checkIns(
                millis(2024, 5, 15) to 2,
                millis(2024, 5, 14) to 2,
            ),
            year = 2024,
            month = 5,
            today = today,
        )
        assertEquals(2, stats.streak)
        assertEquals(2, stats.todayCount)
        assertTrue(stats.todayMet)
        assertEquals(31, stats.monthCells.size)
        assertTrue(stats.heatmapWeeks.isNotEmpty())
    }

    // ===== Phase 30：历史最长连续纪录（打卡口径） =====

    @Test
    fun `最长连续纪录 - 连续段被空日打断时取更长的一段`() {
        // 5-08 ~ 5-11 连着 4 天，5-12 空，5-13 ~ 5-14 连着 2 天
        val counts = mapOf(
            millis(2024, 5, 8) to 1,
            millis(2024, 5, 9) to 1,
            millis(2024, 5, 10) to 1,
            millis(2024, 5, 11) to 1,
            // 5-12 没打卡 → 两段被它断开
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
        )
        assertEquals(4, computeLongestStreak(counts, today))
        // 今天（5-15）还没打卡 → 当前连续从昨天（5-14）往回数 = 2
        assertEquals(2, computeDailyStreak(counts, today))
    }

    @Test
    fun `最长连续纪录 - 单段全程无中断时等于总天数`() {
        val counts = mapOf(
            millis(2024, 5, 11) to 1,
            millis(2024, 5, 12) to 1,
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(5, computeLongestStreak(counts, today))
        assertEquals(5, computeDailyStreak(counts, today))
    }

    @Test
    fun `最长连续纪录 - 今天正在连续中时当前连续与最长纪录都包含今天`() {
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(3, computeDailyStreak(counts, today))
        assertEquals(3, computeLongestStreak(counts, today))
    }

    @Test
    fun `当前连续 - 今天还没打卡时从昨天往回数`() {
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
        )
        // 今天没打卡不算断 —— 从昨天 5-14 起数 = 2
        assertEquals(2, computeDailyStreak(counts, today))
        assertEquals(2, computeLongestStreak(counts, today))
    }

    @Test
    fun `当前连续 - 今天和昨天都没打卡就是 0`() {
        val counts = mapOf(millis(2024, 5, 12) to 1)
        assertEquals(0, computeDailyStreak(counts, today))
        // 纪录还在：5-12 那天自成一段
        assertEquals(1, computeLongestStreak(counts, today))
    }

    @Test
    fun `打卡口径 - 打了卡但没达标也计入连续天数`() {
        // 打卡口径：当天有记录且 count > 0 就算一天，跟「每天 3 次」的目标无关。
        // Phase 30 之前这条断言是 0（达标口径），现在「连续」与「最长纪录」统一成打卡口径。
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(3, computeDailyStreak(counts, today))
        assertEquals(3, computeLongestStreak(counts, today))
    }

    @Test
    fun `打卡口径 - 当前连续与最长纪录同口径 同一份数据下两者一致`() {
        // 今天正在连着的一段同时也是最长的一段 → 两个数字必须完全相等
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(3, computeDailyStreak(counts, today))
        assertEquals(computeDailyStreak(counts, today), computeLongestStreak(counts, today))
    }

    @Test
    fun `打卡口径 - 历史那段更长时当前连续不超过最长纪录`() {
        // 5-01 ~ 5-04 连着 4 天（历史最长），5-14 ~ 5-15 连着 2 天（当前连续）
        val counts = mapOf(
            millis(2024, 5, 1) to 1,
            millis(2024, 5, 2) to 1,
            millis(2024, 5, 3) to 1,
            millis(2024, 5, 4) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(2, computeDailyStreak(counts, today))
        assertEquals(4, computeLongestStreak(counts, today))
    }

    @Test
    fun `最长连续纪录 - count 为 0 的那天不算打卡`() {
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 0,
            millis(2024, 5, 15) to 1,
        )
        // 5-14 断了 → 三天各成一段，最长 1 天
        assertEquals(1, computeLongestStreak(counts, today))
        assertEquals(1, computeDailyStreak(counts, today))
    }

    @Test
    fun `最长连续纪录 - 每周目标习惯与每日目标口径一致`() {
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        val weekly = buildHabitStats(
            habit = habit(targetType = HabitTargetType.WEEKLY, targetCount = 3),
            checkIns = checkIns(
                millis(2024, 5, 13) to 1,
                millis(2024, 5, 14) to 1,
                millis(2024, 5, 15) to 1,
            ),
            allCheckIns = checkIns(
                millis(2024, 5, 13) to 1,
                millis(2024, 5, 14) to 1,
                millis(2024, 5, 15) to 1,
            ),
            year = 2024,
            month = 5,
            today = today,
        )
        val daily = buildHabitStats(
            habit = habit(targetCount = 1),
            checkIns = checkIns(
                millis(2024, 5, 13) to 1,
                millis(2024, 5, 14) to 1,
                millis(2024, 5, 15) to 1,
            ),
            allCheckIns = checkIns(
                millis(2024, 5, 13) to 1,
                millis(2024, 5, 14) to 1,
                millis(2024, 5, 15) to 1,
            ),
            year = 2024,
            month = 5,
            today = today,
        )
        // 打卡粒度仍然是「天」—— 不因为目标是每周的就改成按周
        assertEquals(3, weekly.longestStreak)
        assertEquals(daily.longestStreak, weekly.longestStreak)
        // 但「当前连续」的单位跟着目标类型走：每周目标 → 周数
        // （5-13 / 5-14 / 5-15 都在本周这一周里 → 连续 1 周）
        assertEquals(1, weekly.streak)
        assertEquals(3, daily.streak)
    }

    @Test
    fun `最长连续纪录 - 跨月边界 8-31 与 9-1 相邻算连续`() {
        val counts = mapOf(
            millis(2024, 8, 30) to 1,
            millis(2024, 8, 31) to 1,
            millis(2024, 9, 1) to 1,
            millis(2024, 9, 2) to 1,
        )
        val todaySep = millis(2024, 9, 2)
        assertEquals(4, computeLongestStreak(counts, todaySep))
        assertEquals(4, computeDailyStreak(counts, todaySep))
    }

    @Test
    fun `最长连续纪录 - 闰年 2-28 与 2-29、3-1 相邻算连续`() {
        val counts = mapOf(
            millis(2024, 2, 28) to 1,
            millis(2024, 2, 29) to 1,
            millis(2024, 3, 1) to 1,
        )
        val todayMar = millis(2024, 3, 1)
        assertEquals(3, computeLongestStreak(counts, todayMar))
        assertEquals(3, computeDailyStreak(counts, todayMar))
    }

    @Test
    fun `最长连续纪录 - 闰年跳过 2-29 时 2-28 与 3-1 不算相邻`() {
        val counts = mapOf(
            millis(2024, 2, 28) to 1,
            millis(2024, 3, 1) to 1,
        )
        val todayMar = millis(2024, 3, 1)
        // 差 2 天 → 断成两段，每段 1 天
        assertEquals(1, computeLongestStreak(counts, todayMar))
        assertEquals(1, computeDailyStreak(counts, todayMar))
    }

    @Test
    fun `统计组装 - 最长纪录用全部历史 不被年份窗口截断`() {
        val history = checkIns(
            millis(2023, 12, 30) to 1,
            millis(2023, 12, 31) to 1,
            millis(2024, 1, 1) to 1,
        )
        val stats = buildHabitStats(
            habit = habit(),
            // 显示窗口里只有 2024 年的那条
            checkIns = history.filter { it.date >= millis(2024, 1, 1) },
            allCheckIns = history,
            year = 2024,
            month = 1,
            today = millis(2024, 1, 1),
        )
        assertEquals(3, stats.longestStreak)
    }
}
