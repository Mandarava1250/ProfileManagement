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
 * - 每周 N 次目标的连续周数
 * - 月度打卡表 / 年度热力图的形状与内容
 * - Phase 30：历史最长连续纪录（打卡口径）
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

    // ===== 连续天数 =====

    @Test
    fun `连续天数 - 连续三天都达成就是 3 天`() {
        val counts = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 13) to 1,
        )
        assertEquals(3, computeDailyStreak(counts, today, targetCount = 1))
    }

    @Test
    fun `连续天数 - 中间断掉要重置`() {
        // 今天达成、昨天达成、前天没打卡 → 只能数到 2，前天的记录不能续上
        val counts = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 14) to 1,
            // 5-13 缺勤
        )
        assertEquals(2, computeDailyStreak(counts, today, targetCount = 1))
    }

    @Test
    fun `连续天数 - 今天还没打卡时从昨天续算`() {
        // 今天还没打卡不算断 —— 今天还有机会达成
        val counts = mapOf(
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 13) to 1,
        )
        assertEquals(2, computeDailyStreak(counts, today, targetCount = 1))
    }

    @Test
    fun `连续天数 - 今天和昨天都没打卡就是 0`() {
        assertEquals(0, computeDailyStreak(emptyMap(), today, targetCount = 1))
    }

    @Test
    fun `连续天数 - 补卡把断掉的那天补上后重新连起来`() {
        val before = mapOf(
            millis(2024, 5, 15) to 1,
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 12) to 1,
        )
        // 补卡前：5-14 缺勤 → 只数到 1
        assertEquals(1, computeDailyStreak(before, today, targetCount = 1))

        // 补上 5-14 之后：5-15 → 5-14 → 5-13 → 5-12 重新连成 4 天
        val after = before + (millis(2024, 5, 14) to 1)
        assertEquals(4, computeDailyStreak(after, today, targetCount = 1))
    }

    @Test
    fun `连续天数 - 次数不够的那天不算达成`() {
        // 目标是每天 2 次，5-14 只打了 1 次 → 断在那里
        val counts = mapOf(
            millis(2024, 5, 15) to 2,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 13) to 2,
        )
        assertEquals(1, computeDailyStreak(counts, today, targetCount = 2))
    }

    // ===== 每周目标 =====

    @Test
    fun `每周 N 次目标 - 连续周数从本周往前数`() {
        val weekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(today))
        val weeks = mapOf(
            weekStart to 3,
            millis(2024, 5, 6) to 3,
            millis(2024, 4, 29) to 1,
        )
        assertEquals(2, computeWeeklyStreak(weeks, weekStart, targetCount = 3))
    }

    @Test
    fun `每周 N 次目标 - 本周还没达标时从上周续算`() {
        val weekStart = HabitDates.startOfWeekMillis(HabitDates.toLocalDate(today))
        val weeks = mapOf(
            // 本周没记录
            millis(2024, 5, 6) to 3,
            millis(2024, 4, 29) to 3,
        )
        assertEquals(2, computeWeeklyStreak(weeks, weekStart, targetCount = 3))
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
        assertEquals(2, computeCheckInStreak(counts, today))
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
        assertEquals(5, computeCheckInStreak(counts, today))
    }

    @Test
    fun `最长连续纪录 - 今天正在连续中时当前连续与最长纪录都包含今天`() {
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(3, computeCheckInStreak(counts, today))
        assertEquals(3, computeLongestStreak(counts, today))
    }

    @Test
    fun `当前连续 - 今天还没打卡时从昨天往回数`() {
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
        )
        // 今天没打卡不算断 —— 从昨天 5-14 起数 = 2
        assertEquals(2, computeCheckInStreak(counts, today))
        assertEquals(2, computeLongestStreak(counts, today))
    }

    @Test
    fun `当前连续 - 今天和昨天都没打卡就是 0`() {
        val counts = mapOf(millis(2024, 5, 12) to 1)
        assertEquals(0, computeCheckInStreak(counts, today))
        // 纪录还在：5-12 那天自成一段
        assertEquals(1, computeLongestStreak(counts, today))
    }

    @Test
    fun `最长连续纪录 - 打了卡但没达标的那天也算一天`() {
        // 打卡口径：当天有记录且 count > 0 就算一天，跟「每天 3 次」的目标无关
        val counts = mapOf(
            millis(2024, 5, 13) to 1,
            millis(2024, 5, 14) to 1,
            millis(2024, 5, 15) to 1,
        )
        assertEquals(3, computeLongestStreak(counts, today))
        // 对照：达标口径（现有「连续 N 天」）这一天都没达标 → 0
        assertEquals(0, computeDailyStreak(counts, today, targetCount = 3))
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
        assertEquals(1, computeCheckInStreak(counts, today))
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
        assertEquals(4, computeCheckInStreak(counts, todaySep))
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
        assertEquals(3, computeCheckInStreak(counts, todayMar))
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
        assertEquals(1, computeCheckInStreak(counts, todayMar))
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
