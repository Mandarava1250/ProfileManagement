package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.feature.calendar.data.reminder.EventOccurrenceReminderScheduler
import com.example.personalassistant.feature.calendar.di.CalendarModule
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceExpander
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Named

/**
 * Phase 8 Sub-step 1：取消一条日历事件的提醒。
 *
 * ## 触发时机
 * - [DeleteEventUseCase] 删除事件时
 * - [UpdateEventUseCase] 检测 reminder 由「非空」变「空」时
 * - 用户在编辑页把 reminderMinutes 设为 null 时
 *
 * ## 幂等性
 * - scheduler.cancel(eventId) 对不存在的 id 静默 no-op
 *
 * ## Phase 31：重复事件的 occurrence 闹钟也要取消
 *
 * 重复事件的提醒是**每个 occurrence 一把闹钟**（data uri 带日期），
 * 只取消 `event://{id}` 那把不够 —— 剩下的 occurrence 闹钟还会照响。
 * 所以多出一个 [invoke] 重载：拿到整个 [Event]（带重复规则）时，
 * 把窗口内展开出来的 occurrence 逐个取消。
 *
 * ## 注入细节
 * 用 `@Named(CalendarModule.NAMED_EVENT)` 选择 Event 端专用绑定。
 */
open class CancelEventReminderUseCase @Inject constructor(
    @Named(CalendarModule.NAMED_EVENT) private val scheduler: ReminderScheduler,
) {
    open suspend operator fun invoke(eventId: Long) {
        require(eventId > 0L) { "取消提醒的事件 id 必须大于 0" }
        scheduler.cancel(eventId)
    }

    /**
     * Phase 31：取消某个事件（含它所有 occurrence）的提醒
     *
     * @param event 事件本体（要带 [Event.recurrence] 才算得出 occurrence）
     */
    open suspend operator fun invoke(event: Event) {
        require(event.id > 0L) { "取消提醒的事件 id 必须大于 0" }
        // ⚠️ 这里**必须**走 [invoke]（id 版本）而不是直接调 scheduler.cancel：
        // 子类（测试里的 Fake）通常只重写 id 那个版本，直接调 scheduler 会绕过它。
        invoke(event.id)
        val rule = event.recurrence ?: return
        val occurrenceScheduler = scheduler as? EventOccurrenceReminderScheduler ?: return
        val zone = ZoneId.systemDefault()
        // ⚠️ 锚点必须用 [Event.anchorDate]，**不是** [Event.date]。
        //
        // 传进来的是 occurrence 时，[Event.date] 是 occurrence 日期 ——
        // 从那儿展开出来的 occurrence 日期跟闹钟的 key（`event://{id}/{occurrenceDate}`）对不上，
        // 结果就是「一把都取消不掉」。
        val anchor = Instant.ofEpochMilli(event.anchorDate).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        // 取消窗口 = 排闹钟窗口（[ScheduleEventReminderUseCase]）——
        // 排了多远就得取消多远，否则超出窗口的 occurrence 闹钟永远取消不掉。
        val dates = RecurrenceExpander.expandInRange(
            anchor = anchor,
            rule = rule,
            rangeStart = today,
            rangeEnd = today.plusDays(ScheduleEventReminderUseCase.ALARM_WINDOW_DAYS),
        )
        occurrenceScheduler.cancelOccurrences(event.id, dates)
    }
}
