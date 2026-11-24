package com.example.personalassistant.core.academic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * [SemesterDateResolver] 的单元测试
 *
 * ## 为什么要有这个文件
 *
 * `SemesterDateResolver` 是「学期周次 ↔ 具体日期」的**单一真源**（Phase 30 P6.0 把它从
 * 三套各写各的换算收敛到一处）。它算错**不会崩**，只会安静地错一天 ——
 * 表现为「课表上这周有课，日历上那天没课」这种看着像 bug 的 bug。
 *
 * ## 覆盖什么
 *
 * - `weekNumberOf`：学期开始日边界（+0 / +6 / +7）、**早于开始日返回 null**、
 *   **晚于学期结束日不返回 null**（结束侧由调用方判，resolver 不管上界）、毫秒版同日同周次
 * - `dateOfWeekday`：学期开始日**不是周一**时的偏移（窗口恒为 `[start, start+7)`，
 *   不对齐自然周）、结果的星期几恒等于入参、**互逆性**（N ≥ 1）、第 0 周落到 start 之前、
 *   周次超范围不截断、`dayOfWeek` 越界不抛异常
 * - `totalWeeks`：端点包含（end==start → 1 / end==start+6 → 1 / end==start+7 → 2）、
 *   **end 早于 start 时按 1 周算**
 * - 时区：`toStartOfDayMillis` / `toLocalDate` 往返一致、**夏令时那天只有 23 / 25 小时**、
 *   跨年日期换算
 *
 * ## ⚠️ 为什么每个涉及时区的断言都**显式传 zoneId**
 *
 * `SemesterDateResolver.zone` 是 `object` 初始化时**定格一次**的
 * `ZoneId.systemDefault()`（不是 getter）—— 运行期改 `TimeZone.setDefault()` 不会让它跟着变。
 * 所以写确定性测试时必须走 `zoneId` 形参，别依赖默认值。
 *
 * ⚠️ 只有 `toLocalDate` / `toStartOfDayMillis` 有 `zoneId` 形参；
 * `weekNumberOf(millis, ...)` / `dateOfWeekday(..., millis)` / `totalWeeks` 只有毫秒版，
 * 它们内部固定用默认 `zone`。测这几个时，入参毫秒一律用 `toStartOfDayMillis(date)` 生成 ——
 * 走的是同一个默认时区，往返自洽，与机器在哪个时区无关。
 */
class SemesterDateResolverTest {

    // ===== 测试固件 =====

    /** 无夏令时的固定时区（+8） */
    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 有夏令时的固定时区（美东） */
    private val newYork: ZoneId = ZoneId.of("America/New_York")

    /** UTC */
    private val utc: ZoneId = ZoneId.of("UTC")

    /** 学期开始日 = 2026-09-09（周三） */
    private val wednesdayStart: LocalDate = LocalDate.of(2026, 9, 9)

    /** 学期开始日 = 2026-09-07（周一） */
    private val mondayStart: LocalDate = LocalDate.of(2026, 9, 7)

    init {
        // 固件的前提写死：哪天是星期几由测试自己保证，
        // 别让日期悄悄漂移掉、把「周三偏移」这类语义改掉。
        assertEquals(DayOfWeek.WEDNESDAY, wednesdayStart.dayOfWeek)
        assertEquals(DayOfWeek.MONDAY, mondayStart.dayOfWeek)
    }

    // ===== weekNumberOf：起点侧 =====

    @Test
    fun `学期开始日本身就是第一周`() {
        assertEquals(1, SemesterDateResolver.weekNumberOf(wednesdayStart, wednesdayStart))
    }

    @Test
    fun `第一周覆盖开始日起六天第七天进第二周`() {
        // 周次 N 覆盖 [start + 7(N-1), start + 7N)
        assertEquals(1, SemesterDateResolver.weekNumberOf(wednesdayStart.plusDays(6), wednesdayStart))
        assertEquals(2, SemesterDateResolver.weekNumberOf(wednesdayStart.plusDays(7), wednesdayStart))
    }

    @Test
    fun `早于学期开始日返回 null`() {
        assertNull(SemesterDateResolver.weekNumberOf(wednesdayStart.minusDays(1), wednesdayStart))
        assertNull(SemesterDateResolver.weekNumberOf(wednesdayStart.minusDays(30), wednesdayStart))
    }

    @Test
    fun `晚于学期结束日不返回 null——结束侧由调用方判断`() {
        // ⚠️ 这是**刻意口径**：resolver 只管起点，不管上界。
        // 上界由 WeekCalculator 这类调用方自己判（WeekCalculator.kt:35-37）。
        // 这条把「不判上界」钉死 —— 将来有人想在这里补 null，得先改这条测试。
        val afterEnd = wednesdayStart.plusDays(100)
        val week = SemesterDateResolver.weekNumberOf(afterEnd, wednesdayStart)
        assertNotNull(week)
        assertEquals(15, week)
    }

    @Test
    fun `毫秒版与日期版结果一致`() {
        val startMillis = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val dateMillis = SemesterDateResolver.toStartOfDayMillis(wednesdayStart.plusDays(9))
        assertEquals(
            SemesterDateResolver.weekNumberOf(wednesdayStart.plusDays(9), wednesdayStart),
            SemesterDateResolver.weekNumberOf(dateMillis, startMillis),
        )
    }

    @Test
    fun `同一天内不同时刻周次相同`() {
        // 毫秒版把入参换算成「本地日期」再比 —— 同一天内的时刻差不该影响周次。
        val startMillis = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val midnight = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val noon = midnight + 12 * 60 * 60 * 1000L
        assertEquals(1, SemesterDateResolver.weekNumberOf(midnight, startMillis))
        assertEquals(1, SemesterDateResolver.weekNumberOf(noon, startMillis))
        // 第一周最后一刻（第六天的中午）也还在第一周
        val lastMoment =
            SemesterDateResolver.toStartOfDayMillis(wednesdayStart.plusDays(6)) + 12 * 60 * 60 * 1000L
        assertEquals(1, SemesterDateResolver.weekNumberOf(lastMoment, startMillis))
    }

    // ===== dateOfWeekday：学期开始日不是周一 =====

    @Test
    fun `学期开始日是周三时周一落在开始日之后五天`() {
        // 窗口恒为 [start, start+7)，**不对齐自然周** —— 周一 / 周二落在 start 之后，
        // 而不是回到 start 之前（那是还没开学的日子，不该有课）。
        assertEquals(
            wednesdayStart.plusDays(5),
            SemesterDateResolver.dateOfWeekday(1, 1, wednesdayStart),
        )
    }

    @Test
    fun `学期开始日是周三时周二是开始日之后六天`() {
        assertEquals(
            wednesdayStart.plusDays(6),
            SemesterDateResolver.dateOfWeekday(1, 2, wednesdayStart),
        )
    }

    @Test
    fun `学期开始日是周三时星期三就是开始日本身`() {
        assertEquals(wednesdayStart, SemesterDateResolver.dateOfWeekday(1, 3, wednesdayStart))
    }

    @Test
    fun `学期开始日是周三时第一周七天依次排布`() {
        // 周三(0) 周四(1) 周五(2) 周六(3) 周日(4) 周一(5) 周二(6)
        val expectedOffsets = listOf(0L, 1L, 2L, 3L, 4L, 5L, 6L)
        listOf(3, 4, 5, 6, 7, 1, 2).forEachIndexed { index, dayOfWeek ->
            assertEquals(
                "dayOfWeek=$dayOfWeek 的偏移量不对",
                wednesdayStart.plusDays(expectedOffsets[index]),
                SemesterDateResolver.dateOfWeekday(1, dayOfWeek, wednesdayStart),
            )
        }
    }

    @Test
    fun `结果的星期几恰好等于入参`() {
        (1..7).forEach { dayOfWeek ->
            listOf(mondayStart, wednesdayStart).forEach { start ->
                assertEquals(
                    "start=$start dayOfWeek=$dayOfWeek 的星期几对不上",
                    dayOfWeek,
                    SemesterDateResolver.dateOfWeekday(3, dayOfWeek, start).dayOfWeek.value,
                )
            }
        }
    }

    @Test
    fun `第一周的结果永远不早于学期开始日`() {
        listOf(mondayStart, wednesdayStart).forEach { start ->
            (1..7).forEach { dayOfWeek ->
                val date = SemesterDateResolver.dateOfWeekday(1, dayOfWeek, start)
                assertTrue(
                    "start=$start dayOfWeek=$dayOfWeek 跑到了开始日之前：$date",
                    !date.isBefore(start),
                )
                assertTrue(
                    "start=$start dayOfWeek=$dayOfWeek 跑出了第一周窗口：$date",
                    date.isBefore(start.plusDays(7)),
                )
            }
        }
    }

    @Test
    fun `第二周整体比第一周晚七天`() {
        (1..7).forEach { dayOfWeek ->
            assertEquals(
                SemesterDateResolver.dateOfWeekday(1, dayOfWeek, wednesdayStart).plusDays(7),
                SemesterDateResolver.dateOfWeekday(2, dayOfWeek, wednesdayStart),
            )
        }
    }

    @Test
    fun `周次与星期几互逆——第几周能还原回来`() {
        // 类 KDoc 承诺的性质：weekNumberOf(dateOfWeekday(N, d, start), start) == N
        for (weekNumber in 1..20) {
            for (dayOfWeek in 1..7) {
                val date = SemesterDateResolver.dateOfWeekday(weekNumber, dayOfWeek, wednesdayStart)
                assertEquals(
                    "weekNumber=$weekNumber dayOfWeek=$dayOfWeek 还原不回来（date=$date）",
                    weekNumber,
                    SemesterDateResolver.weekNumberOf(date, wednesdayStart),
                )
            }
        }
    }

    @Test
    fun `第零周落在学期开始日之前且周次为 null`() {
        // ⚠️ 互逆性**只对 N ≥ 1 成立** —— 第 0 周算出来的日期在 start 之前，
        // 换算回去自然是 null（学期外）。
        for (dayOfWeek in 1..7) {
            val date = SemesterDateResolver.dateOfWeekday(0, dayOfWeek, wednesdayStart)
            assertTrue("第 0 周不该落在开始日之后：$date", date.isBefore(wednesdayStart))
            assertNull(SemesterDateResolver.weekNumberOf(date, wednesdayStart))
        }
    }

    @Test
    fun `周次超出学期范围不截断也不抛异常`() {
        // 不返回 null、不 clamp、不抛 —— 直接按 start + (N-1)*7 + offset 算。
        assertEquals(
            wednesdayStart.plusDays(99 * 7 + 5),
            SemesterDateResolver.dateOfWeekday(100, 1, wednesdayStart),
        )
        // 负周次同样不抛
        assertEquals(
            wednesdayStart.minusDays(14),
            SemesterDateResolver.dateOfWeekday(-1, 3, wednesdayStart),
        )
    }

    @Test
    fun `星期几越界不抛异常——静默给出错误结果`() {
        // ⚠️ 把当前行为**钉死**：dayOfWeek 传 0 或 8 时既不校验也不抛异常，
        // 取模之后给出一个「星期几对不上」的日期。
        // 将来若有人想加参数校验，这条会红 —— 那时记得同步改这里的期望值。
        val mondayFromZero = SemesterDateResolver.dateOfWeekday(1, 0, wednesdayStart)
        assertEquals(wednesdayStart.plusDays(4), mondayFromZero) // 实际落在周日
        assertEquals(7, mondayFromZero.dayOfWeek.value)

        val mondayFromEight = SemesterDateResolver.dateOfWeekday(1, 8, wednesdayStart)
        assertEquals(wednesdayStart.plusDays(5), mondayFromEight) // 实际落在周一
        assertEquals(1, mondayFromEight.dayOfWeek.value)
    }

    // ===== totalWeeks =====

    @Test
    fun `开始日与结束日同一天算一周`() {
        val start = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        assertEquals(1, SemesterDateResolver.totalWeeks(start, start))
    }

    @Test
    fun `结束日在开始日六天后仍算一周`() {
        // 端点包含：结束日当天算在本周内
        val start = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val end = SemesterDateResolver.toStartOfDayMillis(wednesdayStart.plusDays(6))
        assertEquals(1, SemesterDateResolver.totalWeeks(start, end))
    }

    @Test
    fun `结束日在开始日七天后算两周`() {
        val start = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val end = SemesterDateResolver.toStartOfDayMillis(wednesdayStart.plusDays(7))
        assertEquals(2, SemesterDateResolver.totalWeeks(start, end))
    }

    @Test
    fun `结束日早于开始日时按一周算`() {
        // ⚠️ 倒挂不抛异常、也不返回 0 —— coerceAtLeast(0) 兜底成 0 天 → 1 周
        val start = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val end = SemesterDateResolver.toStartOfDayMillis(wednesdayStart.minusDays(10))
        assertEquals(1, SemesterDateResolver.totalWeeks(start, end))
    }

    @Test
    fun `十八周学期算十九周`() {
        val start = SemesterDateResolver.toStartOfDayMillis(wednesdayStart)
        val end = SemesterDateResolver.toStartOfDayMillis(wednesdayStart.plusDays(18 * 7))
        assertEquals(19, SemesterDateResolver.totalWeeks(start, end))
    }

    // ===== 时区换算 =====

    @Test
    fun `开始日与毫秒戳往返一致`() {
        listOf(shanghai, utc, newYork).forEach { zone ->
            listOf(wednesdayStart, mondayStart).forEach { date ->
                val millis = SemesterDateResolver.toStartOfDayMillis(date, zone)
                assertEquals(
                    "zone=$zone date=$date 往返不一致",
                    date,
                    SemesterDateResolver.toLocalDate(millis, zone),
                )
            }
        }
    }

    @Test
    fun `夏令时开始当天只有二十三小时`() {
        // 2026-03-08 是美国夏令时开始日（当天 02:00 直接跳到 03:00）
        val dayStart = SemesterDateResolver.toStartOfDayMillis(LocalDate.of(2026, 3, 8), newYork)
        val nextDayStart = SemesterDateResolver.toStartOfDayMillis(LocalDate.of(2026, 3, 9), newYork)
        assertEquals(23L * 60 * 60 * 1000L, nextDayStart - dayStart)
        assertNotEquals(24L * 60 * 60 * 1000L, nextDayStart - dayStart)
    }

    @Test
    fun `夏令时结束当天有二十五小时`() {
        // 2026-11-01 是美国夏令时结束日（当天 02:00 退回 01:00）
        val dayStart = SemesterDateResolver.toStartOfDayMillis(LocalDate.of(2026, 11, 1), newYork)
        val nextDayStart = SemesterDateResolver.toStartOfDayMillis(LocalDate.of(2026, 11, 2), newYork)
        assertEquals(25L * 60 * 60 * 1000L, nextDayStart - dayStart)
        assertNotEquals(24L * 60 * 60 * 1000L, nextDayStart - dayStart)
    }

    @Test
    fun `夏令时切换当天的周次按日历日算不会错一天`() {
        // resolver 用 ChronoUnit.DAYS 按**日历日**算，不是固定 24h 除法 ——
        // 固定除法在夏令时那天会差一天（这正是它存在的理由）。
        val start = LocalDate.of(2026, 3, 2) // 周一
        assertEquals(1, SemesterDateResolver.weekNumberOf(LocalDate.of(2026, 3, 8), start))
        assertEquals(2, SemesterDateResolver.weekNumberOf(LocalDate.of(2026, 3, 9), start))
    }

    @Test
    fun `跨年日期换算正确`() {
        // 2026-01-01T00:00Z 在美东还是 2025 年 —— 跨年那一刻本地日期要算对
        val newYearUtc = 1_767_225_600_000L // 2026-01-01T00:00:00Z
        assertEquals(LocalDate.of(2026, 1, 1), SemesterDateResolver.toLocalDate(newYearUtc, utc))
        assertEquals(LocalDate.of(2026, 1, 1), SemesterDateResolver.toLocalDate(newYearUtc, shanghai))
        assertEquals(LocalDate.of(2025, 12, 31), SemesterDateResolver.toLocalDate(newYearUtc, newYork))
    }

    @Test
    fun `跨年日期往返一致`() {
        listOf(LocalDate.of(2025, 12, 31), LocalDate.of(2026, 1, 1)).forEach { date ->
            val millis = SemesterDateResolver.toStartOfDayMillis(date, shanghai)
            assertEquals(date, SemesterDateResolver.toLocalDate(millis, shanghai))
        }
    }
}
