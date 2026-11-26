package com.example.personalassistant.feature.calendar.data.reminder

import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import java.time.LocalDate

/**
 * Phase 31：事件提醒的「按 occurrence 排闹钟」能力
 *
 * ## 为什么需要它
 *
 * AlarmManager 用 **PendingIntent** 当闹钟的钥匙，而 PendingIntent 的身份
 * **只看 Intent 本身**（action / data / component / extras），
 * **不看 requestCode** —— 也就是说：
 *
 * - 同一个事件的多个 occurrence，如果 data uri 一样（以前是 `event://{id}`），
 *   它们就是**同一个** PendingIntent → 后排的会把先排的**顶掉**，
 *   用户只会收到最后一个 occurrence 的提醒。
 * - 所以 **data uri 必须带上 occurrence 日期**，每个 occurrence 才有自己的闹钟。
 *
 * ## 为什么不是改 ReminderInfo
 *
 * [ReminderInfo] 在 task 模块（那边有并行改动，不能碰），
 * 所以这里给事件端开一个**可选扩展接口**：调度器实现了它就能按 occurrence 排，
 * 没实现就退回「一条闹钟」的旧行为（不影响 task 模块）。
 */
interface EventOccurrenceReminderScheduler {

    /** 为某个 occurrence 排一条闹钟（data uri 带 occurrence 日期） */
    suspend fun scheduleOccurrence(info: ReminderInfo, occurrenceDate: LocalDate)

    /** 取消某个事件在指定 occurrence 上的闹钟 */
    suspend fun cancelOccurrences(eventId: Long, occurrenceDates: List<LocalDate>)
}
