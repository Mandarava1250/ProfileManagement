package com.example.personalassistant.feature.task.data.mapper

import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.core.storage.StoredAttachmentCodec
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.domain.model.RepeatType
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val reminderJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * TaskEntity ↔ Task 的双向映射
 *
 * - toDomain：DB 读取时使用
 * - toEntity：DB 写入时使用
 *
 * Phase 4b：Task 模型持有 `repeatType + repeatDays` 两个独立字段，RepeatRule 对象只在
 * 编辑页 UI 状态里出现。Mapper 不解析 RepeatRule，调用方自行用 [RepeatRule.parseDaysString]
 * / [RepeatRule.formatDaysString] + [RepeatRule.fromRepeatType] 处理。
 *
 * ## Phase 16
 *
 * `sub_tasks` 表已并入 `tasks`，所以这个 Mapper 现在同时承担「任务」与「清单项」两种角色的映射
 * —— 它们本来就是同一个模型。原 `SubTaskMapper` 的职责已并入这里。
 */
internal fun TaskEntity.toDomain(): Task = Task(
    id = id,
    title = title,
    description = description,
    dueDate = dueDate,
    priority = TaskPriority.fromDb(priority),
    isCompleted = isCompleted,
    category = category,
    reminderTime = reminderTime,
    reminderOffsetMinutes = reminderOffsetMinutes,
    reminderAtEnd = reminderAtEnd,
    persistentReminder = persistentReminder,
    reminderRules = runCatching {
        reminderRulesJson?.let { reminderJson.decodeFromString<List<TaskReminderRule>>(it) }
    }.getOrNull() ?: legacyReminderRule(),
    createdAt = createdAt,
    updatedAt = updatedAt,
    repeatType = RepeatType.fromDb(repeatType),
    repeatEndDate = repeatEndDate,
    repeatDays = repeatDays,
    repeatInterval = repeatInterval,
    repeatAnchorDate = repeatAnchorDate,
    repeatRemainingCount = repeatRemainingCount,
    repeatGeneratedCount = repeatGeneratedCount,
    manualOrder = manualOrder,
    holidayStrategy = holidayStrategy,
    // ===== Phase 16：清单体系 =====
    // listId 在 DB 层可空（SQLite 对带 REFERENCES 的新列要求 DEFAULT 为 NULL），
    // Domain 层保证非空 —— 拿不到就按内置收集箱（id = 1）处理。
    listId = listId ?: 1L,
    parentTaskId = parentTaskId,
    // ===== Phase 31 3.3：金额单位换算 =====
    // Entity 存的是**分**（Long），Domain 保留**元**（Double）——
    // 领域模型不改口径（Task.amount 仍是 Double?），只在这一层换算。
    // 方向反了会差 100 倍：1234 分会变成 1234 元。
    amount = amount?.let { centsToYuan(it) },
    startAt = startAt,
    endAt = endAt,
    hasCustomEndTime = hasCustomEndTime,
    completedAt = completedAt,
    isPinned = isPinned,
    attachments = StoredAttachmentCodec.decode(attachmentsJson),
)

internal fun Task.toEntity(): TaskEntity = TaskEntity(
    id = id,
    title = title,
    description = description,
    dueDate = dueDate,
    priority = priority.dbValue,
    isCompleted = isCompleted,
    category = category,
    reminderTime = reminderTime,
    reminderOffsetMinutes = reminderOffsetMinutes,
    reminderAtEnd = reminderAtEnd,
    persistentReminder = persistentReminder,
    reminderRulesJson = reminderJson.encodeToString(reminderRules),
    createdAt = createdAt,
    updatedAt = updatedAt,
    repeatType = repeatType.dbValue,
    repeatEndDate = repeatEndDate,
    repeatDays = repeatDays,
    repeatInterval = repeatInterval,
    repeatAnchorDate = repeatAnchorDate,
    repeatRemainingCount = repeatRemainingCount,
    repeatGeneratedCount = repeatGeneratedCount,
    manualOrder = manualOrder,
    holidayStrategy = holidayStrategy,
    // ===== Phase 16：清单体系 =====
    listId = listId,
    parentTaskId = parentTaskId,
    // ===== Phase 31 3.3：金额单位换算 =====
    // Domain 是**元**（Double），Entity 存**分**（Long）—— 写入方向与读取方向相反。
    amount = amount?.let { yuanToCents(it) },
    startAt = startAt,
    endAt = endAt,
    hasCustomEndTime = hasCustomEndTime,
    completedAt = completedAt,
    isPinned = isPinned,
    attachmentsJson = StoredAttachmentCodec.encodeOrNull(attachments),
)

private fun TaskEntity.legacyReminderRule(): List<TaskReminderRule> = when {
    reminderOffsetMinutes != null -> listOf(
        TaskReminderRule(
            id = "legacy-$id",
            offsetMinutes = reminderOffsetMinutes,
            atEnd = reminderAtEnd,
        ),
    )
    reminderTime != null -> listOf(
        TaskReminderRule(id = "legacy-$id", timeMillis = reminderTime),
    )
    else -> emptyList()
}
