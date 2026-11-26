package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
import java.time.LocalDate

/**
 * 课时例外的**日期归一化**（Phase 31 3.1）
 *
 * ## 为什么必须有这一层
 *
 * [com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier]
 * 判断「这天被停课了吗」用的是**毫秒全等**：
 *
 * ```
 * val dayMillis = SemesterDateResolver.toStartOfDayMillis(date)
 * val suspendedHere = mine.any { it.date == dayMillis }
 * ```
 *
 * 而 UI 上用户选的是「某一天」。如果直接把那一刻的毫秒（带时分秒、
 * 甚至带时区偏移）写进去，那条记录跟 `toStartOfDayMillis(date)` **永远不相等** ——
 * 例外写进去了，课表却毫无变化，而且**不报错、不崩溃**，用户完全无从察觉。
 *
 * 这类「静默写进去但读不出来」的 bug 比崩溃难查得多，所以口径必须钉死：
 * **例外里的 `date` / `movedToDate` 一律是「本地时区当天 00:00」的毫秒时间戳。**
 *
 * ## 为什么委托 [SemesterDateResolver] 而不是自己算
 *
 * 项目的「周次 ↔ 日期」换算已经有单一真源（Phase 30 P6.0 建的），
 * 例外判定、课表渲染、提醒调度三处都走它。这里再写一份 `/ 86_400_000`
 * 就会引入「固定 24 小时除法」在夏令时 / 23-25 小时日那天的差一天问题。
 *
 * ## 纯函数
 *
 * 无 IO、无 Android 依赖（只碰 `java.time`）→ 可以直接跑 JVM 单测。
 */

/**
 * 任意时刻的毫秒时间戳 → **本地时区当天 00:00** 的毫秒时间戳
 *
 * 例：2026-11-04 15:30:00 → 2026-11-04 00:00:00
 */
fun toLocalStartOfDayMillis(millis: Long): Long =
    SemesterDateResolver.toStartOfDayMillis(SemesterDateResolver.toLocalDate(millis))

/**
 * 本地日期 → **本地时区当天 00:00** 的毫秒时间戳
 *
 * 已经是 00:00 的值传进来是**幂等**的（再归一化一次还是同一个值），
 * 所以写路径可以放心地「先归一化再写」，不用关心上游有没有归一化过。
 */
fun toLocalStartOfDayMillis(date: LocalDate): Long =
    SemesterDateResolver.toStartOfDayMillis(date)
