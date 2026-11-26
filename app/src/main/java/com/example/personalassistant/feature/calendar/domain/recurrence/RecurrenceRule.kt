package com.example.personalassistant.feature.calendar.domain.recurrence

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/**
 * Phase 8 Sub-step 9 Step 3：RRULE 重复规则（RFC 5545 §3.3.10 子集）
 *
 * ## 字段语义
 * - [freq]：频率（必填）
 * - [interval]：步长（默认 1）。FREQ=DAILY + INTERVAL=2 表示「每两天」
 * - [count]：总共发生次数（与 [until] 互斥；同时存在时优先 count）
 * - [until]：结束日期（包含当天）。与 count 互斥
 * - [byDay]：WEEKLY 专用，限定具体星期几（空集合 = 该周的所有日）
 * - [byDayOrdinals]：BYDAY 的**序号前缀**（RFC 的 "1MO" / "-1FR"）
 *   - 以前解析时把序号**静默丢掉** → 「每月第一个周一」和「每月最后一个周五」
 *     都退化成「所有周一 / 所有周五」
 *   - 现在序号单独存一份（星期几 → 序号），由 [RecurrenceExpander] 取用
 *   - 序号在 MONTHLY 里表示「当月第 n 个星期几」，在 YEARLY 里表示「当年第 n 个」
 * - [byMonthDay]：MONTHLY 专用，限定日期（1..31，支持负数表示倒数）
 * - [byMonth]：YEARLY 专用，限定月份（1..12）
 * - [bySetPos]：从 RFC 5545 §3.3.10 取子集（如「倒数第一个星期五」）
 *   在**频率周期内**取候选（YEARLY = 年内，MONTHLY = 月内，WEEKLY = 周内）
 * - [wkst]：周开始日（默认 MONDAY，符合 ISO 8601）—— WEEKLY 的「第 0 周」由它划定
 * - [exDates]：被排除的发生日（EXDATE，RFC 5545 §3.8.5.3）
 *   - 展开后从结果里剔除
 *   - 落库在 `event_exdates` 表（见 EventExDateEntity），同时**冗余**写进
 *     RRULE 字符串的 `EXDATE=` 段 —— 这样备份 / 恢复不用改表结构也能带上它
 *
 * ## 不支持的字段（解析时丢弃，不报错）
 * - BYSECOND / BYMINUTE / BYHOUR / BYWEEKNO（细粒度不适用）
 * - RDATE：附加日期集合，本项目暂不实现
 *
 * ## 存储方式
 * - DB 存 RFC 5545 字符串（如 "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE"）
 * - UI 层直接读写 [RecurrenceRule] 对象，提交时 [toRfcString] 转换
 *
 * ## 与 Event 关联
 * Event 通过 `recurrence: RecurrenceRule?` 字段持有（null = 不重复）。
 * 事件的主表 `date` 字段记录**首次发生日期**（DTSTART），后续 occurrence
 * 由 [RecurrenceExpander] 按规则展开。
 */
data class RecurrenceRule(
    val freq: RecurrenceFreq,
    val interval: Int = 1,
    val count: Int? = null,
    val until: LocalDate? = null,
    val byDay: Set<WeekDay> = emptySet(),
    /**
     * Phase 31：BYDAY 的序号前缀（"1MO" → MONDAY→1，"-1FR" → FRIDAY→-1）
     *
     * 为什么单独存一份而不是把 [byDay] 换成一个带序号的新类型：
     * [byDay] 是既有 API（工厂方法、UI、既有测试都在用），换类型等于把
     * 所有调用点一起改掉；序号只是**附加信息**，单独一个 Map 更稳。
     */
    val byDayOrdinals: Map<WeekDay, Int> = emptyMap(),
    val byMonthDay: Set<Int> = emptySet(),
    val byMonth: Set<Int> = emptySet(),
    val bySetPos: Set<Int> = emptySet(),
    val wkst: WeekDay = WeekDay.MONDAY,
    /**
     * Phase 31：EXDATE —— 被排除的发生日
     *
     * 默认空集：旧备份（rrule 字符串里没有 EXDATE 段）解出来就是空集，
     * 行为与改造前完全一致 —— 这是「旧备份可解」的关键。
     */
    val exDates: Set<LocalDate> = emptySet(),
) {
    init {
        require(interval >= 1) { "INTERVAL 必须 >= 1（实际 $interval）" }
        require(count == null || count >= 1) { "COUNT 必须 >= 1（实际 $count）" }
        require(count == null || until == null) { "COUNT 与 UNTIL 互斥" }
        byDay.forEach { d -> require(d in WeekDay.values().toSet()) }
        byDayOrdinals.forEach { (d, ordinal) ->
            require(d in WeekDay.values().toSet())
            require(ordinal != 0 && ordinal in -53..53) { "BYDAY 序号不能为 0 或超出 ±53（实际 $ordinal）" }
        }
        byMonthDay.forEach { d -> require(d != 0 && d in -31..31) { "BYMONTHDAY 不能为 0 或超出 ±31（实际 $d）" } }
        byMonth.forEach { m -> require(m in 1..12) { "BYMONTH 必须在 1..12（实际 $m）" } }
        bySetPos.forEach { p -> require(p != 0 && p in -366..366) { "BYSETPOS 不能为 0 或超出 ±366（实际 $p）" } }
    }

    /** 序列化为 RFC 5545 字符串（例：FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE） */
    fun toRfcString(): String {
        val parts = mutableListOf("FREQ=${freq.rfcName}")
        if (interval != 1) parts.add("INTERVAL=$interval")
        if (count != null) parts.add("COUNT=$count")
        if (until != null) parts.add("UNTIL=${formatUntil(until)}")
        if (byDay.isNotEmpty()) {
            parts.add(
                "BYDAY=" + byDay.sortedBy { it.ordinal }.joinToString(",") { day ->
                    val ordinal = byDayOrdinals[day]
                    if (ordinal == null) day.rfcShort else "$ordinal${day.rfcShort}"
                },
            )
        }
        if (byMonthDay.isNotEmpty()) parts.add("BYMONTHDAY=" + byMonthDay.sorted().joinToString(","))
        if (byMonth.isNotEmpty()) parts.add("BYMONTH=" + byMonth.sorted().joinToString(","))
        if (bySetPos.isNotEmpty()) parts.add("BYSETPOS=" + bySetPos.sorted().joinToString(","))
        if (wkst != WeekDay.MONDAY) parts.add("WKST=${wkst.rfcShort}")
        // Phase 31：EXDATE 段（RFC 里它是独立属性，这里跟着 RRULE 一起存，
        // 好处是备份 / 恢复不用改表结构就能带上排除日期）
        if (exDates.isNotEmpty()) {
            parts.add("EXDATE=" + exDates.sorted().joinToString(",") { formatUntil(it) })
        }
        return parts.joinToString(";")
    }

    /** 人类可读描述（UI 提示） */
    fun describe(): String {
        val every = if (interval == 1) "" else "每 $interval "
        val suffix = when (freq) {
            RecurrenceFreq.DAILY -> "天"
            RecurrenceFreq.WEEKLY -> "周"
            RecurrenceFreq.MONTHLY -> "月"
            RecurrenceFreq.YEARLY -> "年"
        }
        val base = "${every}${freq.rfcName.lowercase().replaceFirstChar { it.uppercase() }}$suffix".trim()
        val days = if (byDay.isNotEmpty()) {
            "（" + byDay.sortedBy { it.ordinal }.joinToString("、") { day ->
                val ordinal = byDayOrdinals[day]
                val label = day.dayOfWeek.toChinese()
                if (ordinal == null) label else if (ordinal > 0) "第${ordinal}个$label" else "倒数第${-ordinal}个$label"
            } + "）"
        } else ""
        val dates = if (byMonthDay.isNotEmpty()) "（${byMonthDay.sorted().joinToString("、")} 日）" else ""
        val months = if (byMonth.isNotEmpty()) "（${byMonth.sorted().joinToString("、")} 月）" else ""
        val end = when {
            count != null -> "，共 $count 次"
            until != null -> "，直到 ${until}"
            else -> ""
        }
        val excluded = if (exDates.isNotEmpty()) "，排除 ${exDates.size} 天" else ""
        return base + days + dates + months + end + excluded
    }

    companion object {
        /**
         * 从 RFC 5545 字符串解析（容错：忽略不认识的字段）
         *
         * @return 解析结果；空字符串或无效字符串返回 null
         */
        fun fromRfcString(rrule: String): RecurrenceRule? {
            val trimmed = rrule.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split(";")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null else part.substring(0, idx).trim().uppercase() to
                        part.substring(idx + 1).trim()
                }
            if (parts.isEmpty()) return null

            val freq = parts.firstOrNull { it.first == "FREQ" }?.second
                ?.let { RecurrenceFreq.values().firstOrNull { f -> f.rfcName == it.uppercase() } }
                ?: return null

            val interval = parts.firstOrNull { it.first == "INTERVAL" }?.second?.toIntOrNull() ?: 1
            val count = parts.firstOrNull { it.first == "COUNT" }?.second?.toIntOrNull()
            val until = parts.firstOrNull { it.first == "UNTIL" }?.second?.let(::parseUntil)

            // Phase 31：BYDAY 解析保留**序号前缀**
            // "MO" → 纯星期几；"1MO" → 当月/当年第 1 个周一；"-1FR" → 最后一个周五
            val byDay = mutableSetOf<WeekDay>()
            val byDayOrdinals = mutableMapOf<WeekDay, Int>()
            parts.firstOrNull { it.first == "BYDAY" }?.second
                ?.split(",")
                ?.forEach { rawToken ->
                    val token = rawToken.trim().uppercase()
                    if (token.length < 2) return@forEach
                    val short = token.substring(token.length - 2)
                    val prefix = token.substring(0, token.length - 2)
                    val weekDay = WeekDay.fromRfcShort(short) ?: return@forEach
                    byDay += weekDay
                    if (prefix.isNotEmpty()) {
                        val ordinal = prefix.toIntOrNull()
                        if (ordinal != null && ordinal != 0) byDayOrdinals[weekDay] = ordinal
                    }
                }

            val byMonthDay = parts.firstOrNull { it.first == "BYMONTHDAY" }?.second
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.toSet()
                ?: emptySet()
            val byMonth = parts.firstOrNull { it.first == "BYMONTH" }?.second
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.toSet()
                ?: emptySet()
            val bySetPos = parts.firstOrNull { it.first == "BYSETPOS" }?.second
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.toSet()
                ?: emptySet()
            val wkst = parts.firstOrNull { it.first == "WKST" }?.second
                ?.let { WeekDay.fromRfcShort(it) }
                ?: WeekDay.MONDAY
            // Phase 31：EXDATE（缺省 = 空集 → 旧备份照常能解）
            val exDates = parts.firstOrNull { it.first == "EXDATE" }?.second
                ?.split(",")
                ?.mapNotNull { parseUntil(it.trim()) }
                ?.toSet()
                ?: emptySet()

            return runCatching {
                RecurrenceRule(
                    freq = freq,
                    interval = interval,
                    count = count,
                    until = until,
                    byDay = byDay,
                    byDayOrdinals = byDayOrdinals,
                    byMonthDay = byMonthDay,
                    byMonth = byMonth,
                    bySetPos = bySetPos,
                    wkst = wkst,
                    exDates = exDates,
                )
            }.getOrNull()
        }

        /** RFC 5545 §3.3.5：UTC 时间（Z 结尾）或本地日期 */
        private fun parseUntil(s: String): LocalDate? {
            return runCatching {
                // YYYYMMDDTHHMMSSZ 或 YYYYMMDD
                val cleaned = s.removeSuffix("Z")
                if (cleaned.length == 8) {
                    LocalDate.of(
                        cleaned.substring(0, 4).toInt(),
                        cleaned.substring(4, 6).toInt(),
                        cleaned.substring(6, 8).toInt(),
                    )
                } else if (cleaned.length >= 8) {
                    LocalDate.of(
                        cleaned.substring(0, 4).toInt(),
                        cleaned.substring(4, 6).toInt(),
                        cleaned.substring(6, 8).toInt(),
                    )
                } else null
            }.getOrNull()
        }

        /**
         * RFC 5545 §3.3.10 的日期格式：`YYYYMMDD`
         *
         * ⚠️ 必须指定 [Locale.ROOT]：`String.format` 默认走**设备当前语言**，
         * 在阿拉伯语等「默认数字不是 ASCII 0-9」的系统上会输出 "٢٠٢٦٠٩٠٧" 这种
         * 阿拉伯-印度数字 —— 而 [parseUntil] 只认 ASCII 数字，于是解析直接失败：
         * `UNTIL` 会静默变成 null（事件永远不结束），`EXDATE` 会静默变成空集（排除日全丢）。
         * 存的是协议文本，就该用与语言无关的格式。
         */
        private fun formatUntil(d: LocalDate): String =
            "%04d%02d%02d".format(Locale.ROOT, d.year, d.monthValue, d.dayOfMonth)

        // ===== 工厂方法 =====

        fun daily(interval: Int = 1) = RecurrenceRule(freq = RecurrenceFreq.DAILY, interval = interval)
        fun weekly(interval: Int = 1, days: Set<WeekDay> = emptySet()) =
            RecurrenceRule(freq = RecurrenceFreq.WEEKLY, interval = interval, byDay = days)
        fun monthly(interval: Int = 1, byMonthDay: Set<Int> = emptySet()) =
            RecurrenceRule(freq = RecurrenceFreq.MONTHLY, interval = interval, byMonthDay = byMonthDay)
        fun yearly(interval: Int = 1, byMonth: Set<Int> = emptySet(), byDay: Set<WeekDay> = emptySet()) =
            RecurrenceRule(freq = RecurrenceFreq.YEARLY, interval = interval, byMonth = byMonth, byDay = byDay)
    }
}

/** DayOfWeek 中文标签（用于 describe 文案） */
internal fun DayOfWeek.toChinese(): String = when (this) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
    else -> name
}
