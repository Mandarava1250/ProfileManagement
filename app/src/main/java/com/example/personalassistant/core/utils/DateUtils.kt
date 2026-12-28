package com.example.personalassistant.core.utils

import com.example.personalassistant.core.academic.SemesterDateResolver
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 时间工具类
 *
 * 设计要点（说明书 6.1）：
 * - 时区问题：所有存储都是 UTC 毫秒时间戳
 * - 课表时间：startTime/endTime 存当天分钟数（0-1439）
 * - 周起始日：默认周一为第一天
 * - 零钱池日期：当天 00:00 的时间戳
 */
object DateUtils {

    /** 默认周起始日（周一=1）*/
    val WEEK_START_DAY_OF_WEEK = java.time.DayOfWeek.MONDAY

    /**
     * 星期几的中文标签（索引 0 = 周一）
     *
     * ## 为什么抽到这里
     *
     * 以前 `WeekHeaderRow`（课表表头）和 `CourseEditScreen`（课程编辑页）
     * 各写了一份 `listOf("周一", ...)`。两份一模一样的东西迟早会只改一处 ——
     * 表头写「周一」、编辑页写「周日」这种对不上的 bug 极难一眼看出来。
     *
     * 故全项目**只保留这一份**。
     */
    val WEEKDAY_LABELS: List<String> = listOf(
        "周一", "周二", "周三", "周四", "周五", "周六", "周日",
    )

    /**
     * 星期几（1=周一 … 7=周日）→ 中文标签
     *
     * @param dayOfWeek 1..7
     * @return 中文标签；越界时返回空串（不给「周一」当兜底 —— 那是骗人）
     */
    fun weekdayLabel(dayOfWeek: Int): String =
        WEEKDAY_LABELS.getOrElse(dayOfWeek - 1) { "" }

    private val zoneId: ZoneId get() = ZoneId.systemDefault()

    // ============== 当天/本周/本月 ==============

    /** 今天 00:00 的时间戳 */
    fun todayStartMillis(): Long =
        LocalDate.now().atStartOfDay(zoneId).toInstant().toEpochMilli()

    /** 今天 23:59:59 的时间戳 */
    fun todayEndMillis(): Long =
        LocalDate.now().atTime(LocalTime.MAX).atZone(zoneId).toInstant().toEpochMilli()

    /** 本周一 00:00 的时间戳 */
    fun weekStartMillis(): Long =
        LocalDate.now().with(WEEK_START_DAY_OF_WEEK).atStartOfDay(zoneId).toInstant().toEpochMilli()

    /** 本周日 23:59:59 的时间戳 */
    fun weekEndMillis(): Long =
        LocalDate.now().with(WEEK_START_DAY_OF_WEEK).plusDays(6)
            .atTime(LocalTime.MAX).atZone(zoneId).toInstant().toEpochMilli()

    /** 本月第一天 00:00 的时间戳 */
    fun monthStartMillis(yearMonth: String? = null): Long {
        val ym = yearMonth ?: currentYearMonth()
        val (y, m) = parseYearMonth(ym)
        return LocalDate.of(y, m, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    /** 下个月第一天 00:00 的时间戳（即本月结束边界） */
    fun monthEndMillis(yearMonth: String? = null): Long {
        val ym = yearMonth ?: currentYearMonth()
        val (y, m) = parseYearMonth(ym)
        return LocalDate.of(y, m, 1).plusMonths(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    // ============== 格式化 ==============

    private val FORMATTER_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA)
    private val FORMATTER_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val FORMATTER_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)
    private val FORMATTER_YEAR_MONTH = DateTimeFormatter.ofPattern("yyyy-MM", Locale.CHINA)
    private val FORMATTER_CHINESE_DATE = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)
    private val FORMATTER_CHINESE_DAY = DateTimeFormatter.ofPattern("d日", Locale.CHINA)

    fun formatDate(timestamp: Long): String =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalDate().format(FORMATTER_DATE)

    fun formatTime(timestamp: Long): String =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalTime().format(FORMATTER_TIME)

    fun formatDateTime(timestamp: Long): String =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalDateTime().format(FORMATTER_DATE_TIME)

    fun formatChineseDate(timestamp: Long): String =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalDate().format(FORMATTER_CHINESE_DATE)

    fun formatChineseDay(timestamp: Long): String =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalDate().format(FORMATTER_CHINESE_DAY)

    /**
     * 截止日期的紧凑文案：今天 / 明天 / 昨天，其余显示月日或带年份的年月日。
     *
     * 日期显示口径由 [formatRelativeDate] 统一维护，调用方只负责决定是否附带时刻。
     */
    fun formatRelativeDate(
        timestamp: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): String = formatRelativeDate(
        date = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate(),
        today = today,
    )

    /** 已取得日期的版本，便于调用方复用同一次时间戳换算。 */
    fun formatRelativeDate(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> if (date.year == today.year) {
            "${date.monthValue}/${date.dayOfMonth}"
        } else {
            "${date.year}/${date.monthValue}/${date.dayOfMonth}"
        }
    }

    fun currentYearMonth(): String = LocalDate.now().format(FORMATTER_YEAR_MONTH)

    /**
     * 解析 "yyyy-MM-dd" 为当天 00:00 的 epoch millis。
     *
     * - 解析失败（包括 null、空串、格式错、日期不存在如 2025-02-30）返回 null
     * - 用于 [com.example.personalassistant.feature.timetable.presentation.components.SemesterCreateDialog]
     *   这类 text input 场景；后续若上 DatePicker，可以替换为 Instant.parse。
     */
    fun parseDate(text: String): Long? = try {
        if (text.isBlank()) {
            null
        } else {
            LocalDate.parse(text.trim(), FORMATTER_DATE)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()        }
    } catch (e: Exception) {
        null
    }

    /** 返回今天的 "yyyy-MM-dd" 字符串（用于表单默认起点） */
    fun todayString(): String = LocalDate.now(zoneId).format(FORMATTER_DATE)

    // ============== 分钟数 ↔ 时间字符串 ==============

    /** 把分钟数（0-1439）格式化为 "HH:mm" */
    fun formatMinutesOfDay(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return String.format(Locale.CHINA, "%02d:%02d", h, m)
    }

    /** 把 "HH:mm" 解析为分钟数（0-1439）*/
    fun parseMinutesOfDay(text: String): Int? = try {
        val parts = text.split(":")
        if (parts.size != 2) {
            null
        } else {
            val h = parts[0].toInt()
            val m = parts[1].toInt()
            if (h !in 0..23 || m !in 0..59) null else h * 60 + m
        }
    } catch (e: Exception) {
        null
    }

    // ============== 周次计算 ==============

    /**
     * 当前学期第几周（1-based）
     *
     * Phase 30 P6.0：委托给 [SemesterDateResolver]（周次换算的单一真源）。
     *
     * @return 学期尚未开始时返回 `null`。
     *   原实现会返回 0 甚至负数（`(负天数 / 7) + 1`）—— 那是个没人看得懂的数，
     *   拿到它的调用方只能自己再判一次。早早返回 null 比返回一个魔数诚实。
     */
    fun currentWeekNumber(semesterStartMillis: Long): Int? =
        SemesterDateResolver.weekNumberOf(
            LocalDate.now(),
            SemesterDateResolver.toLocalDate(semesterStartMillis, zoneId),
        )

    /** 解析 "yyyy-MM" 为 (year, month) */
    fun parseYearMonth(ym: String): Pair<Int, Int> {
        val parts = ym.split("-")
        return parts[0].toInt() to parts[1].toInt()
    }

    /** 计算某月有多少天 */
    fun daysInMonth(year: Int, month: Int): Int =
        java.time.YearMonth.of(year, month).lengthOfMonth()

    // ============== 友好显示 ==============

    /** 距离现在的友好时间描述（"刚刚"/"5 分钟前"/"昨天"/"3 天前"） */
    fun friendlyTimeAgo(timestamp: Long): String {
        val now = System.currentTimeMillis()
        val diff = now - timestamp
        return when {
            diff < 60_000 -> "刚刚"
            diff < 3600_000 -> "${diff / 60_000} 分钟前"
            diff < 86_400_000 -> "${diff / 3600_000} 小时前"
            diff < 7 * 86_400_000 -> "${diff / 86_400_000} 天前"
            else -> formatDate(timestamp)
        }
    }

    // ============== 当前时刻 ==============

    /**
     * 此刻是今天的第几分钟（0..1439）。
     *
     * Phase 26：从 `feature/calendar/.../DayTimelineView.kt` 搬到这里 ——
     * 课表的「现在」线也要用它，课表不该反向依赖日历模块。
     */
    fun currentMinuteOfDay(): Int {
        val now = LocalDateTime.now(ZoneId.systemDefault())
        return now.hour * 60 + now.minute
    }
}
