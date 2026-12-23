package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import com.example.personalassistant.feature.task.domain.reminder.REMINDER_REPEAT_INTERVAL_MILLIS
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * 为一条任务调度提醒。
 *
 * 调用时机：
 * - [UpsertTaskUseCase] 成功写入后，若 task.reminderTime 非空
 *
 * Phase 4a：[ReminderScheduler] 默认实现是 Fake（仅 log），所以这条 UseCase 现在是"声明意图"层；
 * Phase 5 真正接 WorkManager 时无需改这个 UseCase。
 *
 * Phase 8 Sub-step 7：节假日避让。
 * - 调度前调用 [IsHolidayUseCase] 判断 reminderTime 落在哪一天
 * - 若该天是 HOLIDAY → 跳过本次调度（控制台日志说明）
 * - WorkManager / AlarmManager 会重新启动时 / 应用重启时由上游重新触发
 */
open class ScheduleReminderUseCase @Inject constructor(
    private val scheduler: ReminderScheduler,
    private val isHolidayUseCase: IsHolidayUseCase,
) {
    open suspend operator fun invoke(task: Task) {
        val resolved = task.resolveReminderTimes()
        val persistentSlot = resolved.lastOrNull()?.first
        resolved.forEach { (rule, rawTriggerAt) ->
            // 持续提醒只延续最后一条通知，避免多个提前提醒同时建立循环链。
            val persistent = task.persistentReminder && rule == persistentSlot
            val triggerAt = if (persistent && rawTriggerAt <= System.currentTimeMillis()) {
                System.currentTimeMillis() + REMINDER_REPEAT_INTERVAL_MILLIS
            } else {
                rawTriggerAt
            }
            val triggerLocalDate = java.time.Instant.ofEpochMilli(triggerAt)
                .atZone(ZoneId.systemDefault()).toLocalDate()
            if (isHolidayUseCase(triggerLocalDate)) {
                android.util.Log.i(
                    TAG,
                    "[HolidayAware] skip task=${task.id} trigger=${triggerLocalDate} (HOLIDAY)",
                )
                return@forEach
            }
            scheduler.schedule(
                ReminderInfo(
                    taskId = task.id,
                    title = task.title,
                    body = task.description.orEmpty(),
                    triggerAt = java.time.Instant.ofEpochMilli(triggerAt),
                    persistent = persistent,
                    slotIndex = task.slotIndex(rule),
                )
            )
        }
    }

    companion object {
        private const val TAG = "TaskReminder"
    }
}

fun Task.effectiveReminderRules(): List<TaskReminderRule> = reminderRules.ifEmpty {
    when {
        reminderOffsetMinutes != null -> listOf(
            TaskReminderRule(
                id = "legacy-$id",
                offsetMinutes = reminderOffsetMinutes,
                atEnd = reminderAtEnd,
            ),
        )
        reminderTime != null -> listOf(TaskReminderRule(id = "legacy-$id", timeMillis = reminderTime))
        else -> emptyList()
    }
}

/** 解析全部提醒并按时间排序；缺少相对基准的规则会被忽略。 */
fun Task.resolveReminderTimes(): List<Pair<TaskReminderRule, Long>> =
    effectiveReminderRules().mapNotNull { rule ->
        resolveReminderTime(rule)?.let { rule to it }
    }.sortedBy { it.second }

/** 保留旧调用口径：返回最早的一条可解析提醒。 */
fun Task.resolveReminderTime(): Long? = resolveReminderTimes().firstOrNull()?.second

private fun Task.slotIndex(rule: TaskReminderRule): Int =
    effectiveReminderRules().indexOfFirst { it.id == rule.id }.coerceAtLeast(0)

private fun Task.resolveReminderTime(rule: TaskReminderRule): Long? {
    val offset = rule.offsetMinutes ?: return rule.timeMillis
    val base = if (rule.atEnd) {
        endAt ?: startAt ?: dueDate
    } else {
        startAt ?: dueDate
    } ?: return null
    return base - offset * 60_000L
}
