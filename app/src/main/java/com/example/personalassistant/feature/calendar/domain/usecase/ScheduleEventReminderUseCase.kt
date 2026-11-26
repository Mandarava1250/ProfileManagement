package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase
import com.example.personalassistant.feature.calendar.data.reminder.EventOccurrenceReminderScheduler
import com.example.personalassistant.feature.calendar.di.CalendarModule
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceExpander
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Named

/**
 * Phase 8 Sub-step 1：为一条日历事件调度提醒。
 *
 * ## 触发时机
 * - [AddEventUseCase] / [UpdateEventUseCase] 成功写入后，由 ViewModel 调本 UseCase
 *
 * ## 何时不调度
 * - `event.reminder == null` → 用户没设提醒，直接 return
 * - `event.startTime == null` → 全天事件，没有具体时刻，无法算触发时间
 *
 * ## triggerAt 计算
 * `event.startTime - event.reminder * 60_000ms`
 * 即在事件开始前 reminder 分钟触发。
 *
 * ## Phase 31：重复事件**按 occurrence 分别排**
 *
 * 以前重复事件只会排**一条**闹钟（锚点那天的），而且锚点在过去时直接被跳过
 * （「triggerAt already past」）—— 用户定了「每周三提醒」，实际一次都不会响。
 *
 * 现在：
 * - 把重复事件在 [ALARM_WINDOW_DAYS] 天内展开成 occurrence，**每个 occurrence 一条闹钟**
 * - 每条闹钟的 data uri 带 occurrence 日期（否则它们是同一个 PendingIntent，会互相顶掉）
 * - 同一个事件的闹钟条数有上限 [MAX_ALARMS_PER_EVENT]
 *   （「每天重复 + 一年」不能排出一万个闹钟 —— 那会把系统闹钟表撑爆）
 *
 * ## 注入细节
 * 用 `@Named(CalendarModule.NAMED_EVENT)` 选择 Event 端专用绑定，
 * 避免与 task 模块的默认 CompositeReminderScheduler 撞码。
 *
 * 设计取舍：
 * - 不在这里强制校验 `reminder > 0`（允许 0 = 立刻提醒，UI 端会屏蔽）
 * - 不在 UseCase 层处理 SecurityException（实现层已 try/catch）
 */
open class ScheduleEventReminderUseCase @Inject constructor(
    @Named(CalendarModule.NAMED_EVENT) private val scheduler: ReminderScheduler,
    private val isHolidayUseCase: IsHolidayUseCase,
) {
    open suspend operator fun invoke(event: Event) {
        val reminder = event.reminder ?: return
        val startTime = event.startTime ?: return
        val rule = event.recurrence
        val zone = ZoneId.systemDefault()

        // 非重复事件 → 一条闹钟（老行为）
        if (rule == null) {
            scheduleOne(event, startTime, reminder, null, zone)
            return
        }

        // 重复事件 → 每个 occurrence 一条闹钟
        val anchor = Instant.ofEpochMilli(event.date).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        val occurrences = RecurrenceExpander.expandInRange(
            anchor = anchor,
            rule = rule,
            rangeStart = today,
            rangeEnd = today.plusDays(ALARM_WINDOW_DAYS),
        )
        var scheduled = 0
        for (occurrence in occurrences) {
            if (scheduled >= MAX_ALARMS_PER_EVENT) {
                android.util.Log.i(
                    TAG,
                    "[Occurrence] hit cap ($MAX_ALARMS_PER_EVENT) for event=${event.id}, stop scheduling",
                )
                break
            }
            val occurrenceStart = occurrenceStartMillis(startTime, occurrence, zone) ?: continue
            if (scheduleOne(event, occurrenceStart, reminder, occurrence, zone)) scheduled++
        }
    }

    /**
     * 排一条闹钟
     *
     * @param occurrenceDate 该 occurrence 的发生日；null = 非重复事件
     * @return 真的排上了（节假日避让 / 触发时刻已过 → false）
     */
    private suspend fun scheduleOne(
        event: Event,
        startMillis: Long,
        reminder: Int,
        occurrenceDate: LocalDate?,
        zone: ZoneId,
    ): Boolean {
        val triggerMillis = startMillis - reminder * 60_000L
        val triggerDate = Instant.ofEpochMilli(triggerMillis).atZone(zone).toLocalDate()
        if (isHolidayUseCase(triggerDate)) {
            android.util.Log.i(
                TAG,
                "[HolidayAware] skip event=${event.id} trigger=$triggerDate (HOLIDAY)",
            )
            return false
        }
        val info = ReminderInfo(
            taskId = event.id,
            title = event.title,
            body = event.note.orEmpty(),
            triggerAt = Instant.ofEpochMilli(triggerMillis),
        )
        val occurrenceScheduler = scheduler as? EventOccurrenceReminderScheduler
        if (occurrenceDate != null && occurrenceScheduler != null) {
            // Phase 31：带 occurrence 日期的 PendingIntent（每个 occurrence 一把钥匙）
            occurrenceScheduler.scheduleOccurrence(info, occurrenceDate)
        } else {
            scheduler.schedule(info)
        }
        return true
    }

    /** 把「锚点那天的时刻」搬到 occurrence 那天（跨夏令时也不会漂） */
    private fun occurrenceStartMillis(startMillis: Long, occurrence: LocalDate, zone: ZoneId): Long {
        val time = Instant.ofEpochMilli(startMillis).atZone(zone).toLocalTime()
        return occurrence.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    companion object {
        private const val TAG = "EventReminder"

        /**
         * 同一个事件最多排多少条闹钟
         *
         * 为什么要有上限：「每天重复」+ 窗口很长 → occurrence 数量是天文数字，
         * 一次排一万个闹钟会把系统的闹钟表撑爆，用户还完全用不到那么远。
         */
        const val MAX_ALARMS_PER_EVENT = 30

        /** 往未来排多远的闹钟（天） */
        const val ALARM_WINDOW_DAYS = 180L
    }
}
