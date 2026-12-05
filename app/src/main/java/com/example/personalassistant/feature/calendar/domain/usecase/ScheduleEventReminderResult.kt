package com.example.personalassistant.feature.calendar.domain.usecase

/**
 * 排提醒的结果。
 *
 * ## 为什么要有它
 * 同一个事件的闹钟条数有上限（[ScheduleEventReminderUseCase.MAX_ALARMS_PER_EVENT]）。
 * 触到上限时，后面的 occurrence **不会**被排 —— 「每天重复」的事件从第 31 天起就失声了。
 *
 * 这个上限本身是对的（不能排出一万个闹钟把系统表撑爆），
 * 但**用户必须知道**提醒只覆盖了一部分，否则他只会觉得「这 App 的提醒不可靠」。
 *
 * @param scheduled 真的排上的闹钟条数
 * @param droppedOccurrences 因为触到上限而**没排**的 occurrence 数
 */
data class ScheduleEventReminderResult(
    val scheduled: Int = 0,
    val droppedOccurrences: Int = 0,
) {
    companion object {
        /** 没排（用户没设提醒 / 全天事件没有时刻） */
        val NOT_SCHEDULED = ScheduleEventReminderResult(scheduled = 0, droppedOccurrences = 0)
    }
}
