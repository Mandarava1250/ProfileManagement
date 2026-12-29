package com.example.personalassistant.feature.task.presentation.edit

import com.example.personalassistant.core.storage.normalizeDescriptionAttachments
import com.example.personalassistant.core.storage.stripDescriptionAttachments
import com.example.personalassistant.core.utils.AmountParser
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.RepeatType
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskFormSubTask
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.model.parseQuickInput
import java.time.LocalDate
import java.time.ZoneId

internal fun TaskEditUiState.toFormSnapshot(): TaskFormSnapshot = TaskFormSnapshot(
    title = title,
    description = description,
    amountText = amountText,
    priority = priority,
    dueDate = dueDate,
    selectedTagIds = selectedTagIds,
    category = category,
    listId = listId,
    startAt = startAt,
    endAt = endAt,
    hasCustomEndTime = hasCustomEndTime,
    repeatFrequency = repeatRule.frequency,
    repeatInterval = repeatRule.interval,
    repeatDays = repeatRule.days.map { it.name }.toSet(),
    repeatEndDate = repeatRule.endDate?.toString(),
    repeatCount = repeatRule.count,
    repeatAnchorDate = repeatAnchorDate,
    reminderTime = reminderTime,
    reminderOffsetMinutes = reminderOffsetMinutes,
    reminderAtEnd = reminderAtEnd,
    persistentReminder = persistentReminder,
    reminderRules = reminderRules,
    holidayStrategy = holidayStrategy,
    subTasks = subTasks.map { task ->
        TaskFormSubTask(
            title = task.title,
            isCompleted = task.isCompleted,
            manualOrder = task.manualOrder ?: 0L,
        )
    },
    newSubTaskInput = newSubTaskInput,
    attachments = attachments,
)

/** 按设置页勾选的字段生成模板内容；未勾选字段回到默认值，套用时不会覆盖当前任务。 */
internal fun TaskFormSnapshot.filterForTemplate(fields: TaskTemplateFields): TaskFormSnapshot = copy(
    title = if (fields.title) title else "",
    description = if (fields.description) {
        if (fields.attachments) description else stripDescriptionAttachments(description)
    } else "",
    amountText = if (fields.amount) amountText else "",
    priority = if (fields.priority) priority else TaskPriority.NONE,
    dueDate = if (fields.dateTime) dueDate else null,
    selectedTagIds = if (fields.tags) selectedTagIds else emptySet(),
    category = if (fields.category) category else null,
    listId = if (fields.listId) listId else null,
    startAt = if (fields.dateTime) startAt else null,
    endAt = if (fields.dateTime) endAt else null,
    hasCustomEndTime = fields.dateTime && hasCustomEndTime,
    repeatFrequency = if (fields.repeat) repeatFrequency else RepeatType.NONE,
    repeatInterval = if (fields.repeat) repeatInterval else 1,
    repeatDays = if (fields.repeat) repeatDays else emptySet(),
    repeatEndDate = if (fields.repeat) repeatEndDate else null,
    repeatCount = if (fields.repeat) repeatCount else null,
    repeatAnchorDate = if (fields.repeat) repeatAnchorDate else null,
    reminderTime = if (fields.reminder) reminderTime else null,
    reminderOffsetMinutes = if (fields.reminder) reminderOffsetMinutes else null,
    reminderAtEnd = fields.reminder && reminderAtEnd,
    persistentReminder = fields.reminder && persistentReminder,
    reminderRules = if (fields.reminder) reminderRules else emptyList(),
    holidayStrategy = if (fields.holidayStrategy) holidayStrategy else
        com.example.personalassistant.core.holiday.model.HolidayStrategy.SKIP,
    subTasks = if (fields.subTasks) subTasks else emptyList(),
    newSubTaskInput = "",
    attachments = if (fields.attachments) attachments else emptyList(),
)

internal fun TaskEditUiState.restoreSnapshot(
    snapshot: TaskFormSnapshot,
    parentTaskId: Long?,
): TaskEditUiState {
    val restoredSubTasks = snapshot.subTasks.mapIndexed { index, item ->
        Task(
            id = -(index + 1).toLong(),
            parentTaskId = parentTaskId,
            title = item.title,
            isCompleted = item.isCompleted,
            manualOrder = item.manualOrder,
        )
    }
    val repeatDays = RepeatRule.parseDaysString(snapshot.repeatDays.joinToString(","))
    val repeatEndDate = snapshot.repeatEndDate
        ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
    val repeatRule = RepeatRule.fromRepeatType(
        type = snapshot.repeatFrequency,
        customDays = repeatDays,
        interval = snapshot.repeatInterval,
        endDate = repeatEndDate,
        count = snapshot.repeatCount,
    )
    val parsed = parseQuickInput(
        input = snapshot.title,
        today = LocalDate.now(),
        zoneId = ZoneId.systemDefault(),
    )
    val amountError = snapshot.amountText.takeIf { it.isNotBlank() }
        ?.let { if (AmountParser.parse(it) == null) "请输入有效金额" else null }
    return copy(
        isLoading = false,
        title = snapshot.title,
        titleError = null,
        parsedInput = parsed,
        description = normalizeDescriptionAttachments(
            description = snapshot.description,
            attachmentCount = snapshot.attachments.size,
        ),
        amountText = snapshot.amountText,
        amountError = amountError,
        selectedTagIds = snapshot.selectedTagIds,
        priority = snapshot.priority,
        dueDate = snapshot.dueDate,
        category = snapshot.category,
        listId = snapshot.listId,
        startAt = snapshot.startAt,
        endAt = snapshot.endAt,
        hasCustomEndTime = snapshot.hasCustomEndTime,
        repeatRule = repeatRule,
        repeatAnchorDate = snapshot.repeatAnchorDate,
        reminderTime = snapshot.reminderTime,
        reminderOffsetMinutes = snapshot.reminderOffsetMinutes,
        reminderAtEnd = snapshot.reminderAtEnd,
        persistentReminder = snapshot.persistentReminder,
        reminderRules = snapshot.reminderRules,
        holidayStrategy = snapshot.holidayStrategy,
        subTasks = restoredSubTasks,
        subTaskProgress = SubTaskProgress(
            total = restoredSubTasks.size,
            completed = restoredSubTasks.count { it.isCompleted },
        ),
        newSubTaskInput = snapshot.newSubTaskInput,
        attachments = snapshot.attachments,
        showDatePicker = false,
        showListPicker = false,
        showStartPicker = false,
        showEndPicker = false,
        showRepeatRuleSheet = false,
        showCategorySheet = false,
        showCategoryManageSheet = false,
        showReminderPicker = false,
    )
}

/** 套用模板时只覆盖该模板保存时勾选过的字段，其余字段保留当前输入。 */
internal fun TaskEditUiState.applyTemplateContent(
    template: TaskTemplate,
    appliedAttachments: List<com.example.personalassistant.core.storage.StoredAttachment>,
): TaskEditUiState {
    val current = toFormSnapshot()
    val content = template.content
    val fields = template.fields
    val merged = current.copy(
        title = if (fields.title) content.title else current.title,
        description = if (fields.description) content.description else current.description,
        amountText = if (fields.amount) content.amountText else current.amountText,
        priority = if (fields.priority) content.priority else current.priority,
        dueDate = if (fields.dateTime) content.dueDate else current.dueDate,
        startAt = if (fields.dateTime) content.startAt else current.startAt,
        endAt = if (fields.dateTime) content.endAt else current.endAt,
        hasCustomEndTime = if (fields.dateTime) content.hasCustomEndTime else current.hasCustomEndTime,
        category = if (fields.category) content.category else current.category,
        listId = if (fields.listId) content.listId else current.listId,
        selectedTagIds = if (fields.tags) content.selectedTagIds else current.selectedTagIds,
        repeatFrequency = if (fields.repeat) content.repeatFrequency else current.repeatFrequency,
        repeatInterval = if (fields.repeat) content.repeatInterval else current.repeatInterval,
        repeatDays = if (fields.repeat) content.repeatDays else current.repeatDays,
        repeatEndDate = if (fields.repeat) content.repeatEndDate else current.repeatEndDate,
        repeatCount = if (fields.repeat) content.repeatCount else current.repeatCount,
        repeatAnchorDate = if (fields.repeat) content.repeatAnchorDate else current.repeatAnchorDate,
        reminderTime = if (fields.reminder) content.reminderTime else current.reminderTime,
        reminderOffsetMinutes = if (fields.reminder) content.reminderOffsetMinutes else current.reminderOffsetMinutes,
        reminderAtEnd = if (fields.reminder) content.reminderAtEnd else current.reminderAtEnd,
        persistentReminder = if (fields.reminder) content.persistentReminder else current.persistentReminder,
        reminderRules = if (fields.reminder) content.reminderRules else current.reminderRules,
        holidayStrategy = if (fields.holidayStrategy) content.holidayStrategy else current.holidayStrategy,
        subTasks = if (fields.subTasks) content.subTasks else current.subTasks,
        attachments = if (fields.attachments) appliedAttachments else current.attachments,
    )
    return restoreSnapshot(merged, parentTaskId = null)
}
