package com.example.personalassistant.core.academic

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Phase 30 P6.0：**学期周次 ↔ 具体日期**的单一真源。
 *
 * ## 为什么住在 `core/academic` 而不是 `feature/timetable`
 *
 * 消费方有两个域：
 * - `feature/timetable` —— 课表渲染、调课、课程→日历事件
 * - `feature/calendar` —— 日历投影、冲突检测
 *
 * 而 `feature/calendar` **已经**依赖 `feature/timetable`（`CourseDayProjection` 用 `Course`），
 * 反过来再让 timetable 依赖 calendar 就是环。
 * 两个 feature 都能向下依赖 `core` —— 这跟 [GpaRule] 下沉到这里是同一个理由。
 *
 * ## 为什么要有这个类
 *
 * 改造前项目里有**三套**各写各的周次换算：
 *
 * | 位置 | 怎么算 | 判不判学期结束 |
 * |---|---|---|
 * | `feature/calendar/domain/util/WeekCalculator.kt` | 固定 24h 除法 | 判（超期返回 null） |
 * | `core/utils/DateUtils.kt` | `ChronoUnit.DAYS` | **不判**（超期继续变大） |
 * | `service/reminder/CourseReminderScheduler.kt` | 内联的 `ChronoUnit.DAYS` | **不判** |
 *
 * 三套口径只要有一处对不上，就会出现「课表上这周有课，日历上那天没课」这种
 * 看着像 bug 的 bug —— 而且它**不会崩**，只会安静地错一天。
 *
 * ## 口径（定死在这里，别处不要再自己算）
 *
 * - **学期开始日 = 第 1 周的第一天**。
 *   周次 N 覆盖 `[start + 7(N-1), start + 7N)`。
 * - `dayOfWeek`：**1=周一 … 7=周日**（与 `Course` / `CourseSession` 同一套口径）。
 * - 「学期外」= 早于学期开始日 → `weekNumberOf` 返回 `null`。
 *
 * ⚠️ **为什么不是「学期开始日所在自然周的周一」**
 *
 * 那个口径看起来更「自然」，但它会**平移所有既有周次**：
 * 用户按当前口径录的 `weeks = "1-16"` 会整体错位几天，
 * 课表上「第 3 周的课」落到日历上变成了第 2 周 —— 存量用户的课表当场错乱。
 * 所以这里保持与旧 [WeekCalculator] **等价**，只把「固定 24h 除法」换成日历日计算。
 *
 * ## 为什么用 LocalDate 而不是毫秒除法
 *
 * `(dateMillis - startMillis) / 86_400_000` 是**固定 24 小时**的除法，
 * 只要两个时间戳不在同一个「日」边界上（例如设备时区有夏令时，
 * 或某一天只有 23 / 25 小时），差值就不是整天，向下取整后会差一天。
 * `ChronoUnit.DAYS.between` 按**日历日**算，不受小时偏移影响。
 *
 * ## 纯函数
 *
 * 无 IO、无 Android 依赖（只碰 `java.time`）→ 可以直接跑 JVM 单测。
 */
object SemesterDateResolver {

    /** 项目统一时区口径：系统默认时区 */
    val zone: ZoneId = ZoneId.systemDefault()

    /** 毫秒时间戳 → 本地日期 */
    fun toLocalDate(millis: Long, zoneId: ZoneId = zone): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate()

    /** 本地日期 → 当天 00:00 的毫秒时间戳 */
    fun toStartOfDayMillis(date: LocalDate, zoneId: ZoneId = zone): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    /**
     * 某天是学期第几周。
     *
     * @param dateMillis 当天 00:00 的毫秒时间戳
     * @param semesterStartMillis 学期开始日 00:00 的毫秒时间戳
     * @return 1..N 的周次；**早于学期开始日返回 null**
     */
    fun weekNumberOf(dateMillis: Long, semesterStartMillis: Long): Int? =
        weekNumberOf(toLocalDate(dateMillis), toLocalDate(semesterStartMillis))

    /**
     * 某天是学期第几周（日期版）。
     *
     * @return 1..N 的周次；**早于学期开始日返回 null**
     */
    fun weekNumberOf(date: LocalDate, semesterStart: LocalDate): Int? {
        if (date.isBefore(semesterStart)) return null
        return (ChronoUnit.DAYS.between(semesterStart, date) / 7).toInt() + 1
    }

    /**
     * 学期第 N 周里、星期 [dayOfWeek] 的那一天。
     *
     * ## 互逆性
     *
     * 对任意合法的 `N` 与 `dayOfWeek`，都有
     * `weekNumberOf(dateOfWeekday(N, dayOfWeek, start), start) == N`。
     * 这条性质有单测盯着（`SemesterDateResolverTest`）。
     *
     * ## 学期开始日不是周一时会怎样
     *
     * 学期开始日所在的那一周，从 `start` 起算 7 天。
     * 若 `start` 是周三，那这一周里「周一 / 周二」这两天就在 `start` **之后**的下个周期，
     * 否则它们会落到学期开始日之前 —— 那是还没开学的日子，不该有课。
     * 取模处理保证算出来的日期永远 ≥ `start`。
     *
     * @param weekNumber 第几周（1 起）
     * @param dayOfWeek 星期几（1=周一 … 7=周日）
     * @param semesterStartMillis 学期开始日 00:00 的毫秒时间戳
     */
    fun dateOfWeekday(weekNumber: Int, dayOfWeek: Int, semesterStartMillis: Long): LocalDate =
        dateOfWeekday(weekNumber, dayOfWeek, toLocalDate(semesterStartMillis))

    /** [dateOfWeekday] 的日期版 */
    fun dateOfWeekday(weekNumber: Int, dayOfWeek: Int, semesterStart: LocalDate): LocalDate {
        val startDayOfWeek = semesterStart.dayOfWeek.value // 1=周一 … 7=周日
        val offsetInWeek = ((dayOfWeek - startDayOfWeek) + 7) % 7
        // ⚠️ 这里**不能**把 weekNumber 夹到 1。
        // 「第 0 周」是刻意支持的语义 —— 它代表学期开始**之前**的那一周
        // （预习周 / 开学前一周），SemesterDateResolverTest 对它有明确断言。
        // 夹到 1 会把第 0 周挪到第 1 周，那个「之前」就没了。
        return semesterStart.plusDays((weekNumber - 1).toLong() * 7 + offsetInWeek)
    }

    /**
     * 一个学期跨了多少周。
     *
     * 与旧实现 `(end - start) / 24h / 7 + 1` 等价，改用日历日算。
     */
    fun totalWeeks(semesterStartMillis: Long, semesterEndMillis: Long): Int {
        val start = toLocalDate(semesterStartMillis)
        val end = toLocalDate(semesterEndMillis)
        val days = ChronoUnit.DAYS.between(start, end).coerceAtLeast(0)
        return (days / 7).toInt() + 1
    }
}
