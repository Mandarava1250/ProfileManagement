package com.example.personalassistant.feature.calendar.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver

/**
 * Phase 8 Sub-step 9 Step 4：日期 → 学期「第几周」计算器
 *
 * ## 设计
 * - 学期开始日（[semesterStartMillis]）视为第 1 周的第一天（weekNumber = 1）
 * - [dateMillis] < [semesterStartMillis] → 返回 null（学期未开始）
 * - [dateMillis] > [semesterEndMillis] → 返回 null（学期已结束）
 *   **修复了旧实现 (CalendarRepositoryImpl.calculateWeekNumber) 的 endDate 边界 bug**
 *
 * ## Phase 30 P6.0：算法下沉到 [SemesterDateResolver]
 *
 * 改之前项目里有三套各写各的周次换算（这里 / `core/utils/DateUtils` /
 * `service/reminder/CourseReminderScheduler`），三套只要有一处对不上，
 * 就会出现「课表上这周有课，日历上那天没课」这种不会崩、只会安静错一天的 bug。
 *
 * 现在统一委托到 `core/academic/SemesterDateResolver`（单一真源）。
 * 口径与旧实现**等价**，只把「固定 24h 除法」换成了日历日计算
 * —— 固定 24h 除法在设备时区有夏令时、或某天只有 23/25 小时时会差一天。
 *
 * @param dateMillis 当天 00:00 的毫秒时间戳（与 Event.date 语义一致）
 * @param semesterStartMillis 学期开始日 00:00 的毫秒时间戳
 * @param semesterEndMillis 学期结束日 00:00 的毫秒时间戳
 * @return 1..N 的周次；学期外返回 null
 */
object WeekCalculator {
    fun weekNumber(
        dateMillis: Long,
        semesterStartMillis: Long,
        semesterEndMillis: Long,
    ): Int? {
        if (dateMillis < semesterStartMillis) return null
        if (dateMillis > semesterEndMillis) return null
        return SemesterDateResolver.weekNumberOf(dateMillis, semesterStartMillis)
    }
}
