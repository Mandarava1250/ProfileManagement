package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import javax.inject.Inject

/**
 * Phase 31：重建**全部**日历事件的提醒闹钟。
 *
 * ## 为什么需要它
 *
 * AlarmManager 的闹钟在**设备重启**后被系统清空。
 *
 * - 任务提醒：Phase 22.7 起就在开机时扫表重建 ✓
 * - 课程提醒：Phase 30 起也在开机时重排 ✓
 * - **事件提醒**：一直没有 ✗
 *
 * 结果：用户给「项目评审」设了「提前 15 分钟提醒」，重启手机后这个提醒就**永远不响**了，
 * 而且**不打开 App 就再也排不回来** —— 跟任务提醒曾经的那个毛病一模一样，
 * 只是换了个人群（用日历事件的人）。
 *
 * ## 口径
 *
 * - 只重建「**提醒时刻还没到**」的事件（已经过去的事件排了也没意义，响出来是过期信息）
 * - 走 [ScheduleEventReminderUseCase] 而不是直接调 scheduler ——
 *   节假日避让、通知标题正文都在那里统一处理，重建要走同一套规则，
 *   否则「节假日不响」这个承诺在重启后就失效了。
 *
 * ## 与任务侧的关系
 *
 * 结构上完全对应
 * [com.example.personalassistant.feature.task.domain.usecase.RebuildTaskRemindersUseCase] ——
 * 同一套「扫表 → 过滤 → 交给调度 UseCase」的形状。
 */
open class RebuildEventRemindersUseCase @Inject constructor(
    private val calendarRepository: CalendarRepository,
    private val scheduleEventReminder: ScheduleEventReminderUseCase,
) {
    /**
     * 重建全部事件提醒。
     *
     * @return 实际重建的提醒条数（已跳过提醒时刻已经过去的）
     */
    open suspend operator fun invoke(now: Long = System.currentTimeMillis()): Int {
        val events = calendarRepository.getEventsWithReminders()
        var count = 0
        for (event in events) {
            val startTime = event.startTime ?: continue
            val reminderMinutes = event.reminder ?: continue
            // Phase 31：重复事件的提醒是**按 occurrence** 排的，
            // 「提醒时刻已经过去」这个判断不能拿锚点那天的时间戳来算 ——
            // 锚点可能在三个月前，但后面的 occurrence 还没到点。
            // 所以重复事件一律交给 [ScheduleEventReminderUseCase] 逐个 occurrence 判断。
            if (event.recurrence == null) {
                val triggerAt = startTime - reminderMinutes * 60_000L
                // 提醒时刻已经过去 —— 重排也没意义（响出来是过期信息）
                if (triggerAt <= now) continue
            }
            scheduleEventReminder(event)
            count++
        }
        return count
    }
}
