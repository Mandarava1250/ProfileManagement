package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Semester

/**
 * 一个学期的总周数。
 *
 * 学期是「起止日期」而不是「几周」，所以周数要自己算：
 * 学期跨了多少天 ÷ 7 + 1（首周算一周）。
 *
 * 例：09-01 ~ 12-31 共 121 天 → 121 / 7 + 1 = 18 周。
 *
 * ## Phase 30 P6.0
 *
 * 计算下沉到 [SemesterDateResolver]（周次/日期换算的单一真源）。
 * 与旧实现等价，只把「固定 24h 除法」换成日历日计算 ——
 * 固定 24h 除法在设备时区有夏令时、或某天只有 23/25 小时时会差一天。
 */
fun semesterTotalWeeks(semester: Semester): Int =
    SemesterDateResolver.totalWeeks(semester.startDate, semester.endDate)

/**
 * 把周数钳制到 `[0, totalWeeks]`。
 *
 * ## 为什么要钳
 *
 * 翻周的入口是「第 N 周 - 1」，用户在第 1 周继续往前翻就会得到 0，再翻就是 -1。
 * 负周号会让 `Course.appliesToWeek(-1)` 这种判断全部落空 —— 界面看着正常，
 * 课程却一门都不显示，极难排查。
 *
 * 上界同理：学期只有 18 周，翻到第 19 周以后也没有任何课程。
 *
 * @param totalWeeks 学期总周数；0（没有学期 / 学期信息缺失）时钳到 0
 */
fun clampWeekNumber(week: Int, totalWeeks: Int): Int {
    // 没有学期信息时仍然返回 0（调用方据此判断「学期缺失」）
    if (totalWeeks <= 0) return 0
    // 下界保持 0 —— 「第 0 周」是刻意支持的语义（学期开始之前的那一周），
    // SemesterWeeksTest 对「负周号被钳到零」有明确断言。
    return week.coerceIn(0, totalWeeks)
}
