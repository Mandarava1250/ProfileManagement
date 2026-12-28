package com.example.personalassistant.feature.task.presentation.edit

import com.example.personalassistant.core.holiday.model.HolidayStrategy
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.ParsedQuickInput
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 34：步骤（子任务）的完成进度。
 *
 * @param total 步骤总数
 * @param completed 已完成的步骤数
 */
data class SubTaskProgress(
    val total: Int = 0,
    val completed: Int = 0,
) {
    /** 进度比例（0f..1f）；没有步骤时算 0 */
    val fraction: Float
        get() = if (total <= 0) 0f else completed.toFloat() / total

    /** 「2/5」这样的进度文案；没有步骤时返回空串 */
    val label: String
        get() = if (total <= 0) "" else "$completed/$total"
}

/**
 * 任务编辑页 UI 状态
 *
 * - isNew：true 为新建模式（taskId < 0L），false 为编辑模式
 * - isLoading：编辑模式下初始加载任务内容
 * - isSaved：保存/删除成功后置 true，UI 层订阅此字段 popBackStack
 * - canSave：标题非空且不在加载中
 *
 * Phase 4a 扩展字段（接线暂留，UI 暴露下一轮）：
 * - category / categoryChips：分类选择
 * - repeatRule：重复规则（RepeatRule sealed class）
 * - reminderTime：提醒时间戳（null = 未设置）
 */
data class TaskEditUiState(
    val isNew: Boolean = true,
    val isLoading: Boolean = true,
    val title: String = "",
    val titleError: String? = null,

    /**
     * Phase 34：标题里的自然语言解析结果（日期 / 标签 / 清单）。
     *
     * 解析器（[com.example.personalassistant.feature.task.domain.model.parseQuickInput]）
     * 早就写好了，但一直只在清单页的快速输入条上用 —— 新建任务页没接。
     * 这里把它接上：用户写「买牛奶 明天 #Work」，保存时标题是「买牛奶」，
     * 截止时间自动设成明天，标签自动挂上 Work。
     */
    val parsedInput: ParsedQuickInput = ParsedQuickInput(title = "", dueDate = null, sourceText = ""),
    val description: String = "",
    /** 清单金额（元，空串 = 未设置） */
    val amountText: String = "",
    val amountError: String? = null,
    /** 已复制到应用私有目录的附件。 */
    val attachments: List<StoredAttachment> = emptyList(),
    val isImportingAttachments: Boolean = false,
    /** 可供新建任务套用的用户模板。 */
    val templates: List<TaskTemplate> = emptyList(),
    /** 当前任务的标签 id；保存时同步 task_tag_cross_ref */
    val selectedTagIds: Set<Long> = emptySet(),
    val availableTags: List<com.example.personalassistant.feature.task.domain.model.Tag> = emptyList(),
    val priority: TaskPriority = TaskPriority.NONE,
    val dueDate: Long? = null,
    val subTasks: List<Task> = emptyList(),
    val newSubTaskInput: String = "",

    /**
     * Phase 34：步骤（子任务）的完成进度。
     *
     * Microsoft To Do 的「步骤」会显示「2/5」这样的进度 —— 有了它，用户一眼就知道
     * 这件事做到哪儿了。
     */
    val subTaskProgress: SubTaskProgress = SubTaskProgress(),
    val showDatePicker: Boolean = false,

    // ===== Phase 4a 新增 =====
    /** 分类文本（与 Task.category: String? 对齐） */
    val category: String? = null,
    /** 可选的预设分类（用于编辑 chip） */
    val categoryChips: List<TaskCategory> = TaskCategory.PRESETS,

    // ===== Phase 33 新增 =====

    /**
     * 任务归属的清单 id（`tasks.listId`）。
     *
     * 之前这个字段根本不存在 —— FAB 新建的任务一律落进收集箱（id=1），
     * 用户自建的清单选不到。编辑时保留原值，新建时用路由传进来的清单。
     */
    val listId: Long? = TaskList.INBOX_ID,

    /** 可选的清单（抽屉里那一排） */
    val taskLists: List<TaskList> = emptyList(),

    /** 是否显示清单选择 sheet */
    val showListPicker: Boolean = false,

    // ===== Phase 33：日程时段（吸收原「新建事件」的能力）=====

    /**
     * 日程起点（绝对毫秒时间戳）。
     *
     * 与 [endAt] **同时有值** = 这是一个日程，在日历里占一段真实时段；
     * 只有一列有值当作没填（跟日历侧 `SetTaskTimeRangeUseCase` 同一口径）。
     */
    val startAt: Long? = null,

    /** 日程终点（绝对毫秒时间戳） */
    val endAt: Long? = null,

    /** 用户是否单独设置过结束时间；false 时结束时间跟随开始时间。 */
    val hasCustomEndTime: Boolean = false,

    /** 是否显示开始时间 picker */
    val showStartPicker: Boolean = false,

    /** 是否显示结束时间 picker */
    val showEndPicker: Boolean = false,
    /** 重复规则 */
    val repeatRule: RepeatRule = RepeatRule.None,
    /** 首次设定重复时记录的日期锚点，用于月末和闰年不漂移。 */
    val repeatAnchorDate: String? = null,
    /** 提醒时间戳（null = 未设置） */
    val reminderTime: Long? = null,
    /** 相对任务时间提前提醒的分钟数；null 表示固定时间提醒。 */
    val reminderOffsetMinutes: Int? = null,
    /** 相对提醒是否以结束时间为基准。 */
    val reminderAtEnd: Boolean = false,
    /** 是否持续提醒直到任务完成。 */
    val persistentReminder: Boolean = false,
    /** 用户选中的全部提醒规则。 */
    val reminderRules: List<TaskReminderRule> = emptyList(),
    /** 最近使用过的提醒提前分钟数（最多 3 条）。 */
    val recentReminderOffsets: List<Int> = emptyList(),
    /** 是否显示重复规则选择 sheet */
    val showRepeatRuleSheet: Boolean = false,
    /** 是否显示分类选择 sheet */
    val showCategorySheet: Boolean = false,
    /** Phase 34：是否显示分类管理 sheet（新建 / 改名 / 删除 / 改色） */
    val showCategoryManageSheet: Boolean = false,
    /** 是否显示提醒时间 picker */
    val showReminderPicker: Boolean = false,

    val isSaved: Boolean = false,
    val errorMessage: String? = null,

    // ===== Phase 8 Sub-step 8 新增 =====
    /**
     * 节假日处理策略（仅对重复任务生效）。
     *
     * - 默认 [HolidayStrategy.SKIP]（遇到节假日跳过本次提醒）
     * - 用户在 UI 上 4 选 1:SKIP / ADVANCE / POSTPONE / KEEP_NORMAL
     * - 当 [repeatRule] == [RepeatRule.None] 时,该字段不影响行为,但仍会落库
     */
    val holidayStrategy: HolidayStrategy = HolidayStrategy.SKIP,

    // ===== Phase 5b 新增 =====
    /**
     * 一次性信号：UI 层订阅这个布尔位，触发 [androidx.activity.compose.rememberLauncherForActivityResult] 弹权限框。
     *
     * - true：刚保存了带 reminder 的任务且未授权，需要弹申请
     * - Composable 监听到 true 时调 launcher.launch() 然后立刻 [consumeShouldRequestNotificationPermission] 置 false，
     *   防止重组重复弹。
     * - 结果回调走 [TaskEditViewModel.onPermissionResult]。
     */
    val shouldRequestNotificationPermission: Boolean = false,
) {
    val canSave: Boolean
        get() = !isLoading && !isImportingAttachments && title.isNotBlank() &&
            !hasReminderWithoutBase && amountError == null

    val dueDateLabel: String
        get() = dueDate?.let { formatDueDateLabel(it) } ?: "未设置"

    val reminderLabel: String
        get() {
            val active = reminderRules.ifEmpty {
                when {
                    reminderOffsetMinutes != null -> listOf(
                        TaskReminderRule(
                            offsetMinutes = reminderOffsetMinutes,
                            atEnd = reminderAtEnd,
                        ),
                    )
                    reminderTime != null -> listOf(TaskReminderRule(timeMillis = reminderTime))
                    else -> emptyList()
                }
            }
            if (active.isEmpty()) return "未设置"
            val base = if (active.size == 1) {
                taskReminderRuleLabel(active.first())
            } else {
                "已选 ${active.size} 项 · ${taskReminderRuleLabel(active.first())}"
            }
            return if (persistentReminder) "$base · 持续" else base
        }

    val hasReminderBase: Boolean
        get() = dueDate != null || startAt != null || endAt != null

    val hasReminderWithoutBase: Boolean
        get() = reminderRules.any { it.isRelative } && !hasReminderBase

    /** 日程起点文案（Phase 33） */
    val startAtLabel: String
        get() = startAt?.let { formatDateTimeLabel(it) } ?: "未设置"

    /** 日程终点文案（Phase 33） */
    val endAtLabel: String
        get() = endAt?.let { formatDateTimeLabel(it) } ?: "未设置"

    /** 是否构成一个完整日程（起止都有） */
    val hasTimeRange: Boolean
        get() = startAt != null && endAt != null

    /** 日期与时间属性行的展示文案；未选日期时只显示“未设置”。 */
    val dateTimeLabel: String
        get() = when {
            dueDate == null -> "未设置"
            hasTimeRange -> "${dueDateLabel} · ${startAtLabel}–${endAtLabel}"
            else -> dueDateLabel
        }

    val repeatRuleLabel: String
        get() = when (repeatRule.frequency) {
            com.example.personalassistant.feature.task.domain.model.RepeatType.NONE -> "不重复"
            com.example.personalassistant.feature.task.domain.model.RepeatType.DAILY -> if (repeatRule.interval == 1) "每天" else "每 ${repeatRule.interval} 天"
            com.example.personalassistant.feature.task.domain.model.RepeatType.WEEKLY -> if (repeatRule.interval == 1) "每周${if (repeatRule.days.isNotEmpty()) "（${repeatRule.days.sortedBy { it.value }.joinToString("、") { day -> weekDayLabel(day) }}）" else ""}" else "每 ${repeatRule.interval} 周"
            com.example.personalassistant.feature.task.domain.model.RepeatType.MONTHLY -> if (repeatRule.interval == 1) "每月" else "每 ${repeatRule.interval} 个月"
            com.example.personalassistant.feature.task.domain.model.RepeatType.YEARLY -> if (repeatRule.interval == 1) "每年" else "每 ${repeatRule.interval} 年"
        } + when {
            repeatRule.endDate != null -> "，至 ${repeatRule.endDate}"
            repeatRule.count != null -> "，共 ${repeatRule.count} 次"
            else -> ""
        }

    /**
     * Phase 8 Sub-step 8：节假日策略显示文案（UI 用）。
     *
     * 之所以放在 UI state 而不是 enum 自身,是为了遵守
     * "domain enum 与 Android 文案解耦" 的实践。
     */
    val holidayStrategyLabel: String
        get() = when (holidayStrategy) {
            HolidayStrategy.SKIP -> "跳过本次"
            HolidayStrategy.ADVANCE -> "提前到上一工作日"
            HolidayStrategy.POSTPONE -> "推迟到下一工作日"
            HolidayStrategy.KEEP_NORMAL -> "照常提醒"
        }

    /**
     * 当任务不是重复任务时，节假日策略没意义,UI 应该禁用这一组控件。
     * 但默认值 SKIP 仍会落库 —— 编辑老任务保留兼容。
     */
    val isHolidayStrategyEnabled: Boolean
        get() = repeatRule.frequency != com.example.personalassistant.feature.task.domain.model.RepeatType.NONE
}

private fun weekDayLabel(day: java.time.DayOfWeek): String = when (day) {
    java.time.DayOfWeek.MONDAY -> "周一"
    java.time.DayOfWeek.TUESDAY -> "周二"
    java.time.DayOfWeek.WEDNESDAY -> "周三"
    java.time.DayOfWeek.THURSDAY -> "周四"
    java.time.DayOfWeek.FRIDAY -> "周五"
    java.time.DayOfWeek.SATURDAY -> "周六"
    java.time.DayOfWeek.SUNDAY -> "周日"
}

/** 一天的毫秒数 —— 用来判断一个时间戳是不是「正好在 UTC 零点」 */
private const val MILLIS_PER_DAY = 86_400_000L

/**
 * 截止日期文案。
 *
 * Phase 33：截止时间现在能选到具体时刻了，所以文案带上时间。
 *
 * 老数据（Phase 33 之前建的）存的是 DatePicker 给的 **UTC 零点** ——
 * 在 UTC+8 看起来是早上 8 点，平白多个「08:00」很吵。
 * 用「是不是正好落在 UTC 零点」判断，把这类老数据按纯日期显示。
 */
private fun formatDueDateLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(millis).atZone(zone)
    val date = dateTime.toLocalDate()
    val today = LocalDate.now(zone)
    val dayText = DateUtils.formatRelativeDate(date, today)
    // 正好落在 UTC 零点 → 老数据，只显示日期
    if (millis % MILLIS_PER_DAY == 0L) return dayText
    val time = dateTime.toLocalTime()
    return "$dayText ${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

/** 「12/9 15:30」这种日期 + 时刻的文案（Phase 33：日程起止用） */
private fun formatDateTimeLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(millis).atZone(zone)
    return "${dateTime.monthValue}/${dateTime.dayOfMonth} " +
        "${dateTime.hour.toString().padStart(2, '0')}:" +
        "${dateTime.minute.toString().padStart(2, '0')}"
}

private fun formatReminderLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    return "${dateTime.monthValue}/${dateTime.dayOfMonth} " +
        "${dateTime.hour.toString().padStart(2, '0')}:" +
        "${dateTime.minute.toString().padStart(2, '0')}"
}

private fun formatReminderOffset(minutes: Int): String {
    if (minutes == 0) return "准时"
    val days = minutes / 1440
    val hours = (minutes % 1440) / 60
    val mins = minutes % 60
    val parts = buildList {
        if (days > 0) add("${days}天")
        if (hours > 0) add("${hours}小时")
        if (mins > 0) add("${mins}分钟")
    }
    return "提前" + parts.joinToString(" ")
}

internal fun taskReminderRuleLabel(rule: TaskReminderRule): String {
    rule.timeMillis?.let { return formatReminderLabel(it) }
    val offset = rule.offsetMinutes ?: return "无效提醒"
    return if (rule.atEnd) {
        if (offset == 0) "结束时" else "结束前 " + formatReminderOffset(offset).removePrefix("提前")
    } else {
        formatReminderOffset(offset)
    }
}
