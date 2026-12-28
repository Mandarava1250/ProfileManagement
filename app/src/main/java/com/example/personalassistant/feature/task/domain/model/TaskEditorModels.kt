package com.example.personalassistant.feature.task.domain.model

import com.example.personalassistant.core.holiday.model.HolidayStrategy
import com.example.personalassistant.core.storage.StoredAttachment
import kotlinx.serialization.Serializable

/** 新建任务草稿和用户模板共用的任务表单快照。 */
@Serializable
data class TaskFormSnapshot(
    val title: String = "",
    val description: String = "",
    val amountText: String = "",
    val priority: TaskPriority = TaskPriority.NONE,
    val dueDate: Long? = null,
    val selectedTagIds: Set<Long> = emptySet(),
    val category: String? = null,
    val listId: Long? = TaskList.INBOX_ID,
    val startAt: Long? = null,
    val endAt: Long? = null,
    val hasCustomEndTime: Boolean = false,
    val repeatFrequency: RepeatType = RepeatType.NONE,
    val repeatInterval: Int = 1,
    val repeatDays: Set<String> = emptySet(),
    val repeatEndDate: String? = null,
    val repeatCount: Int? = null,
    val repeatAnchorDate: String? = null,
    val reminderTime: Long? = null,
    val reminderOffsetMinutes: Int? = null,
    val reminderAtEnd: Boolean = false,
    val persistentReminder: Boolean = false,
    val reminderRules: List<TaskReminderRule> = emptyList(),
    val holidayStrategy: HolidayStrategy = HolidayStrategy.SKIP,
    val subTasks: List<TaskFormSubTask> = emptyList(),
    val newSubTaskInput: String = "",
    val attachments: List<StoredAttachment> = emptyList(),
)

@Serializable
data class TaskFormSubTask(
    val title: String,
    val isCompleted: Boolean = false,
    val manualOrder: Long = 0L,
)

@Serializable
data class TaskTemplate(
    val id: String,
    val name: String,
    val content: TaskFormSnapshot,
    val createdAt: Long,
    val updatedAt: Long,
    val fields: TaskTemplateFields = TaskTemplateFields(),
)

/** 设置页控制模板保存哪些字段；默认全部记录。 */
@Serializable
data class TaskTemplateFields(
    val title: Boolean = true,
    val description: Boolean = true,
    val dateTime: Boolean = true,
    val priority: Boolean = true,
    val category: Boolean = true,
    val listId: Boolean = true,
    val amount: Boolean = true,
    val tags: Boolean = true,
    val repeat: Boolean = true,
    val reminder: Boolean = true,
    val holidayStrategy: Boolean = true,
    val subTasks: Boolean = true,
    val attachments: Boolean = true,
)

enum class TaskTemplateField {
    TITLE,
    DESCRIPTION,
    DATE_TIME,
    PRIORITY,
    CATEGORY,
    LIST,
    AMOUNT,
    TAGS,
    REPEAT,
    REMINDER,
    HOLIDAY_STRATEGY,
    SUB_TASKS,
    ATTACHMENTS,
}

fun TaskTemplateFields.includes(field: TaskTemplateField): Boolean = when (field) {
    TaskTemplateField.TITLE -> title
    TaskTemplateField.DESCRIPTION -> description
    TaskTemplateField.DATE_TIME -> dateTime
    TaskTemplateField.PRIORITY -> priority
    TaskTemplateField.CATEGORY -> category
    TaskTemplateField.LIST -> listId
    TaskTemplateField.AMOUNT -> amount
    TaskTemplateField.TAGS -> tags
    TaskTemplateField.REPEAT -> repeat
    TaskTemplateField.REMINDER -> reminder
    TaskTemplateField.HOLIDAY_STRATEGY -> holidayStrategy
    TaskTemplateField.SUB_TASKS -> subTasks
    TaskTemplateField.ATTACHMENTS -> attachments
}

fun TaskTemplateFields.with(field: TaskTemplateField, enabled: Boolean): TaskTemplateFields = when (field) {
    TaskTemplateField.TITLE -> copy(title = enabled)
    TaskTemplateField.DESCRIPTION -> copy(description = enabled)
    TaskTemplateField.DATE_TIME -> copy(dateTime = enabled)
    TaskTemplateField.PRIORITY -> copy(priority = enabled)
    TaskTemplateField.CATEGORY -> copy(category = enabled)
    TaskTemplateField.LIST -> copy(listId = enabled)
    TaskTemplateField.AMOUNT -> copy(amount = enabled)
    TaskTemplateField.TAGS -> copy(tags = enabled)
    TaskTemplateField.REPEAT -> copy(repeat = enabled)
    TaskTemplateField.REMINDER -> copy(reminder = enabled)
    TaskTemplateField.HOLIDAY_STRATEGY -> copy(holidayStrategy = enabled)
    TaskTemplateField.SUB_TASKS -> copy(subTasks = enabled)
    TaskTemplateField.ATTACHMENTS -> copy(attachments = enabled)
}

/** 任务根页面需要跨进程保留的导航与筛选状态。 */
data class TaskWorkspaceState(
    val view: ChecklistView = ChecklistView.Default,
    val filter: ChecklistFilter = ChecklistFilter(),
)
