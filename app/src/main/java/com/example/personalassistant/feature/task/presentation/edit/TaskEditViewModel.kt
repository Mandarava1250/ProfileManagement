package com.example.personalassistant.feature.task.presentation.edit

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.holiday.model.HolidayStrategy
import com.example.personalassistant.core.notification.NotificationPermissionRequester
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.TaskAttachmentManager
import com.example.personalassistant.core.storage.appendDescriptionAttachments
import com.example.personalassistant.core.storage.normalizeDescriptionAttachments
import com.example.personalassistant.core.storage.removeDescriptionAttachmentAt
import com.example.personalassistant.core.storage.stripDescriptionAttachments
import com.example.personalassistant.core.utils.AmountParser
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.RepeatType
import com.example.personalassistant.feature.task.domain.model.QuickInputToken
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.parseQuickInput
import com.example.personalassistant.feature.task.domain.model.removeTokenRange
import com.example.personalassistant.feature.task.domain.repository.ReminderPreferencesRepository
import com.example.personalassistant.feature.task.domain.repository.TaskDraftRepository
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import com.example.personalassistant.feature.task.domain.usecase.CancelReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.AddTagToTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTagUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskListUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.GetTaskWithSubTasksUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskListsUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveAllTagsWithCountUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTagsForTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.RemoveTagFromTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.RenameTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.ScheduleReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpdateTaskCategoryColorUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpsertTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.resolveReminderTimes
import com.example.personalassistant.navigation.Screen
import com.example.personalassistant.feature.task.presentation.util.DefaultTagPalette
import com.example.personalassistant.feature.task.presentation.edit.SubTaskProgress
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import java.util.UUID

/** 一小时的毫秒数 —— 设开始时间时自动补一个默认时长（Phase 33） */
private const val ONE_HOUR_MILLIS = 60L * 60L * 1000L
private const val MAX_TASK_ATTACHMENTS = 10

/**
 * 任务编辑页 ViewModel
 *
 * - 构造时从 SavedStateHandle 拿 taskId
 *   - taskId < 0L：新建模式
 *   - taskId > 0L：编辑模式，初始加载 task + subTasks
 * - save() 调 UpsertTaskUseCase，成功后 isSaved = true 触发页面返回
 * - delete() 调 DeleteTaskUseCase，成功后 isSaved = true
 *
 * Phase 4a 新增接线：
 * - save() 成功后调 ScheduleReminderUseCase（按 reminderTime 决定调度）
 * - delete() 成功后调 CancelReminderUseCase
 * - RepeatRule 在 save 时通过 RepeatRule.toRepeatType() 转回 RepeatType enum 写库
 *
 * Phase 5b 新增接线（Compose UI 真接通知权限）：
 * - save() 完成后根据 reminderTime + 权限状态分三路：
 *     1) reminderTime == null           → 直接 scheduleReminder（内部 no-op）
 *     2) reminderTime != null + 已授权   → 直接 scheduleReminder
 *     3) reminderTime != null + 未授权   → 保留 savedTask，置 shouldRequestNotificationPermission=true，等 UI 弹权限框
 * - UI 端 rememberLauncherForActivityResult 的 onResult → onPermissionResult(granted)
 *     - granted=true  → scheduleReminder(savedTask)
 *     - granted=false → 任务照存，errorMessage = 友好提示
 */
/**
 * Phase 5b：通知权限接线层用 open + protected state 暴露，方便测试 fork。
 *
 * 生产用 @HiltViewModel 注入。
 */
@HiltViewModel
open class TaskEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getTaskWithSubTasks: GetTaskWithSubTasksUseCase,
    private val upsertTask: UpsertTaskUseCase,
    private val deleteTask: DeleteTaskUseCase,
    private val scheduleReminder: ScheduleReminderUseCase,
    private val cancelReminder: CancelReminderUseCase,
    private val reminderPreferencesRepository: ReminderPreferencesRepository,
    private val notificationPermissionRequester: NotificationPermissionRequester,
    // Phase 33：分类候选（预设 + 已用过的自定义分类）与清单列表
    private val observeTaskCategories: ObserveTaskCategoriesUseCase,
    private val observeTaskLists: ObserveTaskListsUseCase,
    private val observeAllTags: ObserveAllTagsWithCountUseCase,
    private val observeTagsForTask: ObserveTagsForTaskUseCase,
    private val removeTagFromTask: RemoveTagFromTaskUseCase,
    // Phase 34：分类的增删改（分类有了自己的表，不再只是自由文本）
    private val createTaskCategory: CreateTaskCategoryUseCase,
    private val renameTaskCategory: RenameTaskCategoryUseCase,
    private val deleteTaskCategory: DeleteTaskCategoryUseCase,
    private val updateTaskCategoryColor: UpdateTaskCategoryColorUseCase,
    // Phase 34：标题里的 #标签 在保存时挂到任务上
    private val createTag: CreateTagUseCase,
    private val addTagToTask: AddTagToTaskUseCase,
    // Phase 34：标题里的 ~清单 在保存时落到那个清单
    private val createTaskList: CreateTaskListUseCase,
    private val draftRepository: TaskDraftRepository,
    private val templateRepository: TaskTemplateRepository,
    private val attachmentStore: TaskAttachmentManager,
) : ViewModel() {

    private val taskId: Long = savedStateHandle.get<Long>(Screen.EditTask.ARG_TASK_ID) ?: -1L
    private val isNew: Boolean = taskId <= 0L
    private var initialNewTaskDateConsumed = false

    /** 从日历新建时预填当前选中日；只生效一次，不改后续用户选择。 */
    fun setInitialNewTaskDate(millis: Long) {
        // 已恢复的草稿优先于路由默认日期，避免从日历打开时覆盖用户上次填写。
        if (!isNew || initialNewTaskDateConsumed || lastSavedDraft != null) return
        initialNewTaskDateConsumed = true
        updateEditorState { it.copy(dueDate = millis) }
    }

    /**
     * Phase 5b: 改 `protected` 让单测 / 仪表测试能 fork VM 子类喂初始 state。
     * - 生产代码（HiltViewModel）行为不变：UI 仍只通过 [uiState] 读
     * - Fake 子类在 init { _uiState.value = ... } 直接覆盖
     */
    private var draftPersistenceEnabled = false
    private var lastSavedDraft: TaskFormSnapshot? = null
    private var attachmentImportJob: Job? = null

    /** 新建步骤的临时负 id 计数器；必须早于 init 块初始化。 */
    private var nextTempSubTaskId = -1L

    protected val _uiState = MutableStateFlow(
        TaskEditUiState(
            isNew = isNew,
            templates = templateRepository.loadAll(),
        ),
    )
    val uiState: StateFlow<TaskEditUiState> = _uiState.asStateFlow()

    /** 表单状态统一出口：新建模式下立即同步写入草稿，避免退出页面时最后修改丢失。 */
    private fun updateEditorState(transform: (TaskEditUiState) -> TaskEditUiState) {
        val current = _uiState.value
        val next = transform(current)
        if (next == current) return
        _uiState.value = next
        if (draftPersistenceEnabled && isNew && !next.isSaved) {
            val snapshot = next.toFormSnapshot()
            if (snapshot != lastSavedDraft) {
                draftRepository.saveDraft(snapshot)
                lastSavedDraft = snapshot
            }
        }
    }

    /**
     * Phase 5b：保存成功但 reminder 待权限审批时，暂存要调度的 task。
     * 权限回调 [onPermissionResult] 时取出来 scheduleReminder。
     * 用 var 而非 SavedStateHandle —— 权限回调通常在同一 viewModelScope 内发生。
     */
    private var pendingReminderTask: Task? = null

    /**
     * Phase 31：编辑模式下已加载的**原任务**快照。
     *
     * ## 为什么需要它
     *
     * 修复前 `save()` 是「重新 `new` 一个 Task」，只填 UI 能编辑的那几个字段：
     * title / description / priority / dueDate / category / reminderTime /
     * repeatType / repeatDays / holidayStrategy。
     *
     * 而 [Task] 还有这些字段：**全部落到默认值**：
     * `listId`（踢回收集箱）、`amount`（金额清空 → 一键记账永远报「没有有效金额」）、
     * `isPinned`（置顶丢失）、`isCompleted` / `completedAt`（完成状态丢失）、
     * `repeatEndDate`（重复截止日丢失）、`manualOrder`（手动排序丢失）、
     * `startAt` / `endAt`（日历时段丢失）、`createdAt`（被刷新 → 污染今日完成率统计）。
     *
     * 再叠上 `TaskDao.insert` 当时是 `REPLACE`（整行覆盖）→ **这些丢失全部落库**。
     *
     * 现在改成「从原任务 `copy` 出新值，只覆盖 UI 真正编辑的字段」。
     */
    private var loadedTask: Task? = null
    private var loadedTagIds: Set<Long> = emptySet()

    init {
        // Phase 33：分类候选 —— 内置预设 + 已经在任务里用过的自定义分类。
        // 之前 categoryChips 是个永远没人赋值的死字段（只有 4 个写死预设）。
        viewModelScope.launch {
            observeTaskCategories().collect { categories ->
                updateEditorState { state ->
                    // 用户刚新建的分类在任务落库前还不在数据库里 ——
                    // 收集器一 emit 就会把它从候选里冲掉，所以把「当前选中的」那个保回来。
                    val selected = state.category
                    val merged = if (selected != null &&
                        categories.none { it.name == selected }
                    ) {
                        TaskCategory.candidates(categories.map { it.name } + selected)
                    } else {
                        categories
                    }
                    state.copy(categoryChips = merged)
                }
            }
        }
        // Phase 33：清单列表 —— 新建任务页要能选归属清单
        viewModelScope.launch {
            observeTaskLists().collect { lists ->
                updateEditorState { it.copy(taskLists = lists.map { entry -> entry.list }) }
            }
        }
        viewModelScope.launch {
            observeAllTags().collect { tags ->
                updateEditorState { state ->
                    state.copy(
                        availableTags = tags,
                        selectedTagIds = if (state.isNew && tags.isNotEmpty()) {
                            state.selectedTagIds.filter { id -> tags.any { it.id == id } }.toSet()
                        } else {
                            state.selectedTagIds
                        },
                    )
                }
            }
        }
        if (!isNew) {
            viewModelScope.launch {
                observeTagsForTask(taskId).collect { tags ->
                    val ids = tags.map { tag -> tag.id }.toSet()
                    loadedTagIds = ids
                    updateEditorState { it.copy(selectedTagIds = ids) }
                }
            }
        }
        viewModelScope.launch {
            reminderPreferencesRepository.observeRecentOffsets().collect { offsets ->
                updateEditorState { it.copy(recentReminderOffsets = offsets) }
            }
        }
        if (isNew) {
            val draft = draftRepository.loadDraft()
            if (draft != null && draft != TaskFormSnapshot()) {
                _uiState.value = _uiState.value.restoreSnapshot(draft, parentTaskId = null)
                lastSavedDraft = draft
                nextTempSubTaskId = -(draft.subTasks.size + 1).toLong()
            } else {
                updateEditorState { it.copy(isLoading = false) }
            }
            draftPersistenceEnabled = true
        } else {
            viewModelScope.launch {
                val result = getTaskWithSubTasks(taskId)
                if (result == null) {
                    updateEditorState {
                        it.copy(isLoading = false, errorMessage = "任务不存在")
                    }
                    return@launch
                }
                // Phase 31：记住原任务，save() 时从它 copy（保住 UI 不编辑的字段）
                loadedTask = result.task
                val loadedAttachments = result.task.attachments
                updateEditorState {
                    it.copy(
                        isLoading = false,
                        title = result.task.title,
                        description = normalizeDescriptionAttachments(
                            description = result.task.description.orEmpty(),
                            attachmentCount = loadedAttachments.size,
                        ),
                        amountText = result.task.amount?.let { value ->
                            java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
                        }.orEmpty(),
                        priority = result.task.priority,
                        dueDate = result.task.dueDate,
                        subTasks = result.subTasks,
                        // Phase 34：步骤进度（2/5）
                        subTaskProgress = SubTaskProgress(
                            total = result.subTasks.size,
                            completed = result.subTasks.count { it.isCompleted },
                        ),
                        category = result.task.category,
                        // Phase 4b：从 repeatType + repeatDays 共同还原 RepeatRule
                        repeatRule = RepeatRule.fromRepeatType(
                            result.task.repeatType,
                            customDays = RepeatRule.parseDaysString(result.task.repeatDays),
                            interval = result.task.repeatInterval,
                            endDate = result.task.repeatEndDate?.let {
                                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
                            },
                            count = result.task.repeatRemainingCount?.plus(1),
                        ),
                        repeatAnchorDate = result.task.repeatAnchorDate,
                        reminderTime = result.task.reminderTime,
                        reminderOffsetMinutes = result.task.reminderOffsetMinutes,
                        reminderAtEnd = result.task.reminderAtEnd,
                        persistentReminder = result.task.persistentReminder,
                        reminderRules = result.task.reminderRules,
                        // Phase 8 Sub-step 8：节假日策略落库字段加载
                        holidayStrategy = result.task.holidayStrategy,
                        // Phase 33：归属清单
                        listId = result.task.listId,
                        // Phase 33：日程时段（起止都有值 = 日历里的日程块）
                        startAt = result.task.startAt,
                        endAt = result.task.endAt,
                        hasCustomEndTime = result.task.hasCustomEndTime,
                        attachments = loadedAttachments,
                    )
                }
            }
        }
    }

    // ===== 文本字段 =====

    fun onTitleChange(value: String) {
        // Phase 34：标题里解析自然语言（日期 / 标签 / 清单）—— 滴答的核心交互之一
        val parsed = parseQuickInput(
            input = value,
            today = LocalDate.now(),
            zoneId = ZoneId.systemDefault(),
        )
        updateEditorState { state ->
            state.copy(
                title = value,
                titleError = if (value.isBlank()) "标题不能为空" else null,
                parsedInput = parsed,
                // ⚠️ 只在用户**还没手动设过**截止时间时才采用解析值 ——
                // 用户手动挑的日期不能被标题里的字覆盖（与清单页 addItemWithDetails 同一口径）
                dueDate = if (state.dueDate == null) parsed.dueDate else state.dueDate,
            )
        }
    }

    /**
     * Phase 34：点掉 chip = 把标题里对应的那一段删掉（重新解析后 chip 就没了）。
     *
     * 靠 [com.example.personalassistant.feature.task.domain.model.QuickInputToken.range]
     * 定位 —— 那是这段在**原始输入**里的下标区间。
     */
    fun onRemoveParsedToken(token: QuickInputToken) {
        val current = _uiState.value.title
        val stripped = removeTokenRange(current, token.range)
        onTitleChange(stripped)
    }

    fun onDescriptionChange(value: String, removedAttachmentOrdinals: List<Int> = emptyList()) {
        val currentAttachments = _uiState.value.attachments
        val removed = removedAttachmentOrdinals
            .distinct()
            .mapNotNull { currentAttachments.getOrNull(it) }
        val removedOrdinals = removedAttachmentOrdinals.toSet()
        updateEditorState { state ->
            state.copy(
                description = value,
                attachments = state.attachments.filterIndexed { index, _ -> index !in removedOrdinals },
            )
        }
        if (isNew && removed.isNotEmpty()) {
            viewModelScope.launch { attachmentStore.deleteAll(removed) }
        }
    }

    fun onAmountChange(value: String) {
        val error = when {
            value.isBlank() -> null
            AmountParser.parse(value) == null -> "请输入有效金额"
            else -> null
        }
        updateEditorState { it.copy(amountText = value, amountError = error) }
    }

    fun toggleTag(tag: Tag) {
        updateEditorState { state ->
            val selected = state.selectedTagIds
            state.copy(
                selectedTagIds = if (tag.id in selected) selected - tag.id else selected + tag.id,
            )
        }
    }

    /**
     * 新建自定义标签并立即选中。
     *
     * 同名标签由 [CreateTagUseCase] 复用已有记录，不会产生重复标签；
     * 任务保存时沿用它已有的关联逻辑把 selectedTagIds 写入交叉表。
     */
    fun createAndSelectTag(displayName: String, colorHex: Long) {
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                val tag = createTag(displayName = trimmed, colorHex = colorHex)
                updateEditorState { state ->
                    state.copy(selectedTagIds = state.selectedTagIds + tag.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                updateEditorState { it.copy(errorMessage = e.message ?: "标签名称不合法") }
            } catch (e: Exception) {
                updateEditorState {
                    it.copy(errorMessage = "创建标签失败：${e.message ?: "未知错误"}")
                }
            }
        }
    }

    // ===== 优先级 =====

    fun onPriorityChange(priority: TaskPriority) {
        updateEditorState { it.copy(priority = priority) }
    }

    // ===== 截止日期 =====

    fun toggleDatePicker() {
        updateEditorState { it.copy(showDatePicker = !it.showDatePicker) }
    }

    fun onDateSelected(dateMillis: Long?) {
        updateEditorState { it.copy(dueDate = dateMillis, showDatePicker = false) }
    }

    fun onScheduleSelected(
        due: Long?,
        start: Long?,
        end: Long?,
        hasCustomEndTime: Boolean,
    ) {
        updateEditorState {
            it.copy(
                dueDate = due,
                startAt = start,
                endAt = end ?: start,
                hasCustomEndTime = start != null && end != null && hasCustomEndTime,
                showDatePicker = false,
                repeatAnchorDate = it.repeatAnchorDate ?: due?.let { millis ->
                    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                },
            )
        }
    }

    fun clearDueDate() {
        updateEditorState {
            it.copy(
                dueDate = null,
                startAt = null,
                endAt = null,
                hasCustomEndTime = false,
            )
        }
    }

    // ===== 分类 =====

    fun onCategoryChange(categoryName: String?) {
        updateEditorState { it.copy(category = categoryName, showCategorySheet = false) }
    }

    /**
     * Phase 34：用户新建了一个分类。
     *
     * Phase 33 时分类是自由文本（直接写进 `tasks.category`）；
     * Phase 34 起分类有自己的表（`task_categories`），所以这里**先落库**再选中它 ——
 * 这样分类有名字 + 颜色，而且筛选面板里能选到它。
     *
     * ⚠️ 重名 → 报错（「已存在同名分类：X」），不静默选中别人那条。
     */
    fun onCategoryCreate(categoryName: String) {
        val trimmed = categoryName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val created = createTaskCategory(trimmed, TaskCategory.CUSTOM_COLOR_HEX)
            if (created == null) {
                updateEditorState { it.copy(errorMessage = "已存在同名分类：$trimmed") }
                return@launch
            }
            updateEditorState { state ->
                state.copy(
                    category = created.name,
                    showCategorySheet = false,
                    // 用同一份合并逻辑重建候选 —— 去重 + 配色都在 TaskCategory.candidates 里
                    categoryChips = TaskCategory.candidates(
                        state.categoryChips.map { it.name } + created.name
                    ),
                )
            }
        }
    }

    /** Phase 34：重命名分类（分类管理页用）。 */
    fun onCategoryRename(id: Long, newName: String) {
        viewModelScope.launch {
            // 先记住旧名 —— 改名后要判断「正在选中的分类是不是就是它」
            val oldName = _uiState.value.categoryChips.firstOrNull { it.id == id }?.name
            val renamed = renameTaskCategory(id, newName)
            if (renamed == null) {
                updateEditorState { it.copy(errorMessage = "已存在同名分类：${newName.trim()}") }
                return@launch
            }
            // 分类名改了 → 数据层已同步改掉 tasks.category；这里把 UI 上选中的名字也换掉
            updateEditorState { state ->
                state.copy(
                    category = if (state.category == oldName) renamed.name else state.category,
                )
            }
        }
    }

    /** Phase 34：删除分类（分类管理页用）。挂在它上面的任务会被置空分类。 */
    fun onCategoryDelete(id: Long) {
        viewModelScope.launch {
            val deleted = deleteTaskCategory(id)
            if (!deleted) {
                updateEditorState { it.copy(errorMessage = "内置分类不可删除") }
            }
        }
    }

    /** Phase 34：改分类颜色（分类管理页用）。 */
    fun onCategoryColorChange(id: Long, colorHex: Long) {
        viewModelScope.launch {
            updateTaskCategoryColor(id, colorHex)
        }
    }

    fun toggleCategorySheet() {
        updateEditorState { it.copy(showCategorySheet = !it.showCategorySheet) }
    }

    /** Phase 34：打开分类管理 sheet。 */
    fun showCategoryManageSheet() {
        updateEditorState { it.copy(showCategoryManageSheet = true, showCategorySheet = false) }
    }

    /** Phase 34：关闭分类管理 sheet。 */
    fun dismissCategoryManageSheet() {
        updateEditorState { it.copy(showCategoryManageSheet = false) }
    }

    /**
     * Phase 34：新建分类（分类管理页用）。
     *
     * 走 [CreateTaskCategoryUseCase] —— 重名会返回 null，这里报出来。
     */
    fun onCategoryManageCreate(name: String, colorHex: Long) {
        viewModelScope.launch {
            val created = createTaskCategory(name, colorHex)
            if (created == null) {
                updateEditorState { it.copy(errorMessage = "已存在同名分类：${name.trim()}") }
            }
        }
    }

    // ===== 所属清单（Phase 33）=====

    fun toggleListPicker() {
        updateEditorState { it.copy(showListPicker = !it.showListPicker) }
    }

    fun onListChange(listId: Long) {
        updateEditorState { it.copy(listId = listId, showListPicker = false) }
    }

    // ===== 日程时段（Phase 33：吸收原「新建事件」的能力）=====

    fun toggleStartPicker() {
        updateEditorState { it.copy(showStartPicker = !it.showStartPicker) }
    }

    fun toggleEndPicker() {
        updateEditorState { it.copy(showEndPicker = !it.showEndPicker) }
    }

    /**
     * 设开始时间。
     *
     * 还没设结束时间（或结束早于开始）时自动补一个「开始 + 1 小时」——
     * 只填一半的话日历上不占时段（跟日历侧 `SetTaskTimeRangeUseCase` 同一口径）。
     */
    fun onStartAtChange(millis: Long?) {
        updateEditorState { state ->
            val start = millis
            val end = when {
                start == null -> null
                state.endAt == null || !state.hasCustomEndTime -> start
                else -> state.endAt
            }
            state.copy(startAt = start, endAt = end, showStartPicker = false)
        }
    }

    fun onEndAtChange(millis: Long?) {
        updateEditorState {
            it.copy(
                endAt = millis,
                hasCustomEndTime = millis != null && millis != it.startAt,
                showEndPicker = false,
            )
        }
    }

    /** 清除时段 → 退回普通待办 */
    fun clearTimeRange() {
        updateEditorState { it.copy(startAt = null, endAt = null, hasCustomEndTime = false) }
    }

    // ===== 重复规则 =====

    fun onRepeatRuleChange(rule: RepeatRule) {
        updateEditorState { it.copy(repeatRule = rule, showRepeatRuleSheet = false) }
    }

    fun toggleRepeatRuleSheet() {
        updateEditorState { it.copy(showRepeatRuleSheet = !it.showRepeatRuleSheet) }
    }

    // ===== 提醒 =====

    fun onReminderChange(millis: Long?) {
        updateEditorState {
            it.copy(
                reminderTime = millis,
                reminderOffsetMinutes = if (millis == null) it.reminderOffsetMinutes else null,
                reminderAtEnd = if (millis == null) it.reminderAtEnd else false,
                showReminderPicker = false,
            )
        }
    }

    fun onReminderSelected(
        millis: Long?,
        offsetMinutes: Int?,
        reminderAtEnd: Boolean = false,
        persistent: Boolean = false,
    ) {
        val rule = when {
            millis != null -> TaskReminderRule.at(millis)
            offsetMinutes != null -> TaskReminderRule.relative(offsetMinutes, reminderAtEnd)
            else -> null
        }
        onReminderRulesSelected(listOfNotNull(rule), persistent)
    }

    fun onReminderRulesSelected(rules: List<TaskReminderRule>, persistent: Boolean) {
        val selected = rules.distinctBy {
            Triple(it.timeMillis, it.offsetMinutes, it.atEnd)
        }
        val first = selected.firstOrNull()
        updateEditorState {
            it.copy(
                reminderRules = selected,
                reminderTime = first?.timeMillis,
                reminderOffsetMinutes = first?.offsetMinutes,
                reminderAtEnd = first?.offsetMinutes != null && first.atEnd,
                persistentReminder = selected.isNotEmpty() && persistent,
                showReminderPicker = false,
            )
        }
        viewModelScope.launch {
            selected.filter { it.offsetMinutes != null && !it.atEnd }
                .forEach { reminderPreferencesRepository.recordRecentOffset(it.offsetMinutes!!) }
        }
    }

    fun clearReminder() {
        updateEditorState {
            it.copy(
                reminderTime = null,
                reminderOffsetMinutes = null,
                reminderAtEnd = false,
                persistentReminder = false,
                reminderRules = emptyList(),
            )
        }
    }

    fun toggleReminderPicker() {
        updateEditorState { it.copy(showReminderPicker = !it.showReminderPicker) }
    }

    // ===== Phase 8 Sub-step 8：节假日策略 =====

    /**
     * 用户在 UI 上 4 选 1 切换 [HolidayStrategy]
     *
     * 注意：当 [TaskEditUiState.isHolidayStrategyEnabled] == false（非重复任务）时,
     * UI 应当禁用控件,这里仍允许设置值,但不会影响实际行为。
     */
    fun onHolidayStrategyChange(strategy: HolidayStrategy) {
        updateEditorState { it.copy(holidayStrategy = strategy) }
    }

    // ===== 子清单 =====

    fun onNewSubTaskInputChange(value: String) {
        updateEditorState { it.copy(newSubTaskInput = value) }
    }

    fun addSubTask() {
        val title = _uiState.value.newSubTaskInput.trim()
        if (title.isEmpty()) return
        val item = Task(
            // Phase 34：给一个**临时负 id**。
            //
            // 以前所有新建的子项 id 都是 0L（默认值）—— 于是「勾掉第一步」
            // 会把**所有**步骤一起勾掉（`toggleSubTaskComplete` 按 id 匹配）。
            // 负 id 在库里不存在，不会撞上真实行；落库时会重置成 0 让 Room 自增。
            id = nextTempSubTaskId--,
            parentTaskId = if (isNew) null else taskId,
            title = title,
            manualOrder = _uiState.value.subTasks.size.toLong(),
        )
        updateEditorState {
            val withNew = it.copy(
                subTasks = it.subTasks + item,
                newSubTaskInput = "",
            )
            withNew.copy(subTaskProgress = progressOf(withNew.subTasks))
        }
    }

    fun toggleSubTaskComplete(id: Long) {
        updateEditorState { state ->
            val toggled = state.copy(
                subTasks = state.subTasks.map { item ->
                    if (item.id == id) item.copy(isCompleted = !item.isCompleted) else item
                },
            )
            toggled.copy(subTaskProgress = progressOf(toggled.subTasks))
        }
    }

    fun deleteSubTask(id: Long) {
        updateEditorState { state ->
            val without = state.copy(subTasks = state.subTasks.filter { it.id != id })
            without.copy(subTaskProgress = progressOf(without.subTasks))
        }
    }

    /** Phase 34：步骤（子任务）的完成进度。 */
    private fun progressOf(subTasks: List<Task>): SubTaskProgress = SubTaskProgress(
        total = subTasks.size,
        completed = subTasks.count { it.isCompleted },
    )

    // ===== 草稿 / 模板 / 附件 =====

    /** 清空新建任务的全部输入，并同步删除草稿及其附件。 */
    fun clearEdit() {
        if (!isNew) return
        val current = _uiState.value
        val restoredDynamicFields = TaskEditUiState(
            isNew = true,
            isLoading = false,
            categoryChips = current.categoryChips,
            taskLists = current.taskLists,
            availableTags = current.availableTags,
            recentReminderOffsets = current.recentReminderOffsets,
            templates = current.templates,
        )
        draftRepository.clearDraft()
        attachmentImportJob?.cancel()
        attachmentImportJob = null
        lastSavedDraft = restoredDynamicFields.toFormSnapshot()
        _uiState.value = restoredDynamicFields
        nextTempSubTaskId = -1L
        if (current.attachments.isNotEmpty()) {
            viewModelScope.launch { attachmentStore.deleteAll(current.attachments) }
        }
    }

    /** 按设置页勾选的字段保存模板；附件会复制为模板专属文件。 */
    fun saveAsTemplate(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            updateEditorState { it.copy(errorMessage = "模板名称不能为空") }
            return
        }
        val fields = templateRepository.loadTemplateFields()
        val snapshot = _uiState.value.toFormSnapshot()
        updateEditorState { it.copy(isImportingAttachments = true) }
        viewModelScope.launch {
            var copiedAttachments = emptyList<StoredAttachment>()
            var committed = false
            try {
                if (fields.attachments && snapshot.attachments.isNotEmpty()) {
                    val copied = attachmentStore.copyStored(snapshot.attachments)
                    copiedAttachments = copied.stored
                    if (copied.failedCount > 0) {
                        attachmentStore.deleteAll(copiedAttachments)
                        updateEditorState {
                            it.copy(
                                isImportingAttachments = false,
                                errorMessage = "模板附件复制失败，请重试",
                            )
                        }
                        return@launch
                    }
                }
                val existing = templateRepository.loadAll()
                    .firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
                val now = System.currentTimeMillis()
                val template = TaskTemplate(
                    id = UUID.randomUUID().toString(),
                    name = trimmed,
                    content = snapshot.filterForTemplate(fields).copy(attachments = copiedAttachments),
                    createdAt = now,
                    updatedAt = now,
                    fields = fields,
                )
                val templates = templateRepository.save(template)
                committed = true
                if (existing != null) {
                    val stillUsed = templates
                        .flatMap { it.content.attachments }
                        .map { it.uri }
                        .toSet()
                    attachmentStore.deleteAll(
                        existing.content.attachments.filterNot { it.uri in stillUsed },
                    )
                }
                updateEditorState {
                    it.copy(templates = templates, isImportingAttachments = false)
                }
            } catch (e: CancellationException) {
                if (!committed) attachmentStore.deleteAll(copiedAttachments)
                throw e
            } catch (_: Exception) {
                if (!committed && copiedAttachments.isNotEmpty()) attachmentStore.deleteAll(copiedAttachments)
                updateEditorState {
                    it.copy(
                        isImportingAttachments = false,
                        errorMessage = "保存模板失败，请重试",
                    )
                }
            }
        }
    }

    fun applyTemplate(templateId: String) {
        val template = _uiState.value.templates.firstOrNull { it.id == templateId } ?: return
        val currentAttachments = _uiState.value.attachments
        updateEditorState { it.copy(isImportingAttachments = true) }
        viewModelScope.launch {
            var copiedAttachments = emptyList<StoredAttachment>()
            var committed = false
            try {
                if (template.fields.attachments) {
                    val copied = attachmentStore.copyStored(template.content.attachments)
                    copiedAttachments = copied.stored
                    if (copied.failedCount > 0) {
                        attachmentStore.deleteAll(copiedAttachments)
                        updateEditorState {
                            it.copy(
                                isImportingAttachments = false,
                                errorMessage = "模板附件复制失败，请重试",
                            )
                        }
                        return@launch
                    }
                }
                updateEditorState { current ->
                    val restored = current.applyTemplateContent(template, copiedAttachments)
                    val restoredDescription = if (template.fields.description && !template.fields.attachments) {
                        stripDescriptionAttachments(restored.description)
                    } else {
                        restored.description
                    }
                    restored.copy(
                        description = normalizeDescriptionAttachments(
                            description = restoredDescription,
                            attachmentCount = restored.attachments.size,
                        ),
                        selectedTagIds = restored.selectedTagIds.filter { id ->
                            current.availableTags.any { it.id == id }
                        }.toSet(),
                        category = restored.category?.takeIf { name ->
                            current.categoryChips.any { it.name == name }
                        },
                        listId = restored.listId?.takeIf { id ->
                            current.taskLists.any { it.id == id }
                        } ?: current.listId ?: TaskList.INBOX_ID,
                        isImportingAttachments = false,
                    )
                }
                committed = true
                nextTempSubTaskId = -(_uiState.value.subTasks.size + 1).toLong()
                if (template.fields.attachments && isNew && currentAttachments.isNotEmpty()) {
                    attachmentStore.deleteAll(currentAttachments)
                }
            } catch (e: CancellationException) {
                if (!committed) attachmentStore.deleteAll(copiedAttachments)
                throw e
            } catch (_: Exception) {
                if (!committed && copiedAttachments.isNotEmpty()) attachmentStore.deleteAll(copiedAttachments)
                updateEditorState {
                    it.copy(
                        isImportingAttachments = false,
                        errorMessage = "套用模板失败，请重试",
                    )
                }
            }
        }
    }

    fun deleteTemplate(templateId: String) {
        val template = _uiState.value.templates.firstOrNull { it.id == templateId }
        val templates = templateRepository.delete(templateId)
        updateEditorState { it.copy(templates = templates) }
        template?.content?.attachments?.takeIf { it.isNotEmpty() }?.let { attachments ->
            viewModelScope.launch { attachmentStore.deleteAll(attachments) }
        }
    }

    fun addAttachments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val remaining = MAX_TASK_ATTACHMENTS - _uiState.value.attachments.size
        if (remaining <= 0) {
            updateEditorState { it.copy(errorMessage = "最多添加 $MAX_TASK_ATTACHMENTS 个附件") }
            return
        }
        updateEditorState { it.copy(isImportingAttachments = true) }
        attachmentImportJob?.cancel()
        attachmentImportJob = viewModelScope.launch {
            try {
                val result = attachmentStore.copyAll(uris)
                val accepted = result.stored.take(remaining)
                val overflow = result.stored.drop(remaining)
                if (overflow.isNotEmpty()) attachmentStore.deleteAll(overflow)
                val rejected = result.failedCount + (if (overflow.isEmpty()) 0 else 1)
                updateEditorState { state ->
                    val description = appendDescriptionAttachments(state.description, accepted.size)
                    state.copy(
                        description = description,
                        attachments = state.attachments + accepted,
                        isImportingAttachments = false,
                        errorMessage = when {
                            overflow.isNotEmpty() -> "最多添加 $MAX_TASK_ATTACHMENTS 个附件，其余未加入"
                            rejected > 0 -> "有 $rejected 个附件复制失败"
                            else -> state.errorMessage
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateEditorState {
                    it.copy(
                        isImportingAttachments = false,
                        errorMessage = "附件复制失败，请重试",
                    )
                }
            }
        }
    }

    fun removeAttachment(uri: String) {
        val currentAttachments = _uiState.value.attachments
        val ordinal = currentAttachments.indexOfFirst { it.uri == uri }
        if (ordinal < 0) return
        val removed = currentAttachments[ordinal]
        updateEditorState { state ->
            state.copy(
                description = removeDescriptionAttachmentAt(state.description, ordinal),
                attachments = state.attachments.filterNot { it.uri == uri },
            )
        }
        if (isNew) {
            viewModelScope.launch { attachmentStore.delete(removed.uri) }
        }
    }

    // ===== 保存 / 删除 =====

    fun save() {
        val state = _uiState.value
        if (state.title.isBlank()) {
            updateEditorState { it.copy(titleError = "标题不能为空") }
            return
        }
        if (state.amountError != null) return
        viewModelScope.launch {
            try {
                val (repeatType, customDays) = RepeatRule.toRepeatType(state.repeatRule)
                // Phase 34：标题里的日期 / 标签 / 清单在保存时拆出来 ——
                // 「买牛奶 明天 #Work」存成 标题「买牛奶」+ 截止明天 + 标签 Work
                val parsed = state.parsedInput
                val amount = state.amountText.takeIf { it.isNotBlank() }?.let(AmountParser::parse)
                val finalTitle = parsed.title.takeIf { it.isNotBlank() } ?: state.title.trim()
                // Phase 34：标题里的 `~清单` 优先于表单里选的清单
                // （与清单页 addItem 同一口径：`~` 是显式意图，表单里那个是默认）
                val targetListId = parsed.listToken?.let { token ->
                    resolveListIdByName(token.name)
                } ?: state.listId
                // Phase 33：起止都有值才算一个日程（只有一列 = 没填完整，当作没时段）
        val hasRange = state.startAt != null && state.endAt != null
                // Phase 31：**从原任务 copy**，只覆盖 UI 真正编辑的字段。
                //
                // 修复前这里是「重新 new 一个 Task」，其余字段（listId / amount / isPinned /
                // isCompleted / completedAt / repeatEndDate / manualOrder / startAt / endAt /
                // createdAt）全部落默认值 → 配合 REPLACE 整行覆盖 → 任务被踢回收集箱、
                // 金额清空、置顶与完成状态丢失、日历时段丢失、创建时间被刷新。
                //
                // 新建模式（loadedTask == null）才走「从零构造」。
                val base = loadedTask
                val task = if (base != null) {
                    base.copy(
                        title = finalTitle,
                        amount = amount,
                        description = state.description.takeIf { it.isNotBlank() },
                        priority = state.priority,
                        dueDate = state.dueDate,
                        category = state.category,
                        reminderTime = state.reminderTime,
                        reminderOffsetMinutes = state.reminderOffsetMinutes,
                        reminderAtEnd = state.reminderAtEnd,
                        persistentReminder = state.persistentReminder,
                        reminderRules = state.reminderRules,
                        repeatType = repeatType,
                        // Phase 4b：把 CustomWeekdays 序列化为 "MON,..." 字符串，让自定义星期真持久化
                        repeatDays = RepeatRule.formatDaysString(customDays),
                        repeatInterval = state.repeatRule.interval,
                        repeatEndDate = state.repeatRule.endDate?.atStartOfDay(ZoneId.systemDefault())
                            ?.toInstant()?.toEpochMilli(),
                        repeatRemainingCount = state.repeatRule.count?.let { if (it > 1) it - 1 else 0 },
                        repeatAnchorDate = (base.repeatAnchorDate ?: state.dueDate?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                        }).takeIf { state.repeatRule.frequency != RepeatType.NONE },
                        // Phase 8 Sub-step 8：节假日处理策略落库
                        holidayStrategy = state.holidayStrategy,
                        // Phase 33：归属清单（用户可能在表单里改了）
                        listId = targetListId ?: base.listId,
                        // Phase 33：日程时段（起止都有才算日程）
                        startAt = if (hasRange) state.startAt else null,
                        endAt = if (hasRange) state.endAt else null,
                        hasCustomEndTime = if (hasRange) state.hasCustomEndTime else false,
                        attachments = state.attachments,
                        // updatedAt 刷新（内容确实变了）；createdAt **保持原值**
                        updatedAt = System.currentTimeMillis(),
                    )
                } else {
                    Task(
                        id = 0L,
                        title = finalTitle,
                        amount = amount,
                        description = state.description.takeIf { it.isNotBlank() },
                        priority = state.priority,
                        dueDate = state.dueDate,
                        category = state.category,
                        reminderTime = state.reminderTime,
                        reminderOffsetMinutes = state.reminderOffsetMinutes,
                        reminderAtEnd = state.reminderAtEnd,
                        persistentReminder = state.persistentReminder,
                        reminderRules = state.reminderRules,
                        repeatType = repeatType,
                        repeatDays = RepeatRule.formatDaysString(customDays),
                        repeatInterval = state.repeatRule.interval,
                        repeatEndDate = state.repeatRule.endDate?.atStartOfDay(ZoneId.systemDefault())
                            ?.toInstant()?.toEpochMilli(),
                        repeatRemainingCount = state.repeatRule.count?.let { if (it > 1) it - 1 else 0 },
                        repeatAnchorDate = state.repeatRule.frequency.takeIf {
                            it != RepeatType.NONE
                        }?.let { state.dueDate?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                        } },
                        holidayStrategy = state.holidayStrategy,
                        // Phase 33：归属清单（默认收集箱，可由用户在表单里改）
                        listId = targetListId ?: TaskList.INBOX_ID,
                        // Phase 33：日程时段（起止都有才算日程）
                        startAt = if (hasRange) state.startAt else null,
                        endAt = if (hasRange) state.endAt else null,
                        hasCustomEndTime = if (hasRange) state.hasCustomEndTime else false,
                        attachments = state.attachments,
                    )
                }
        val newRowId = upsertTask(task, state.subTasks)
                // Phase 34：标题里的 #标签 挂到刚存的任务上
                // （同名标签复用已有的，没有就新建 —— 与清单页 attachTagByName 同一口径）
                parsed.tagTokens.forEach { token ->
                    attachTagByName(newRowId, token.name)
                }
                val currentTagIds = if (isNew) emptySet() else loadedTagIds
                val desiredTagIds = state.selectedTagIds
                (currentTagIds - desiredTagIds).forEach { tagId ->
                    runCatching { removeTagFromTask(newRowId, tagId) }
                }
                (desiredTagIds - currentTagIds).forEach { tagId ->
                    runCatching { addTagToTask(newRowId, tagId) }
                }
                val savedTask = task.copy(id = newRowId)
                if (isNew) {
                    draftRepository.clearDraft()
                    draftPersistenceEnabled = false
                } else {
                    val keptUris = state.attachments.map { it.uri }.toSet()
                    val removed = loadedTask?.attachments.orEmpty()
                        .filterNot { it.uri in keptUris }
                    if (removed.isNotEmpty()) attachmentStore.deleteAll(removed)
                }
                // Phase 5b：按 reminder + 权限分三路调度
                // 等权限结果落定后再关页；否则 launcher 所在页面先消失，
                // 系统权限框返回时会把整个任务流带回桌面。
                if (handleReminderAfterSave(savedTask)) {
                    updateEditorState { it.copy(isSaved = true) }
                }
            } catch (e: IllegalArgumentException) {
                updateEditorState { it.copy(titleError = e.message ?: "保存失败") }
            } catch (e: Exception) {
                updateEditorState { it.copy(errorMessage = e.message ?: "保存失败") }
            }
        }
    }

    /**
     * Phase 5b：保存后调度提醒，按权限状态分三路。
     *
     * 1) [Task.reminderTime] == null          → 直接 scheduleReminder（UseCase 内部 no-op）
     * 2) 已授权                                 → 直接 scheduleReminder
     * 3) 未授权 + 有 reminderTime               → 暂存 savedTask，等权限回调
     */
    private suspend fun handleReminderAfterSave(task: Task): Boolean {
        // 先取消旧调度（含持续提醒链与旧通知），再按最新设置重新调度。
        cancelReminder(task.id)
        if (task.resolveReminderTimes().isEmpty()) {
            scheduleReminder(task)
            return true
        }
        if (notificationPermissionRequester.isGranted()) {
            scheduleReminder(task)
            return true
        }
        pendingReminderTask = task
        updateEditorState {
            it.copy(shouldRequestNotificationPermission = true)
        }
        return false
    }

    /**
     * Phase 34：按名字把标签挂到任务上（标题里的 `#Work`）。
     *
     * 同名标签**复用**已有的（[CreateTagUseCase] 内部 fetch-or-create），
     * 没有才新建 —— 新建用调色板默认色，与「新建标签」面板一致。
     *
     * 失败不打断保存 —— 标签挂不上不该让整条任务存不进去。
     */
    private suspend fun attachTagByName(taskId: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        runCatching {
            val tag = createTag(
                displayName = trimmed,
                colorHex = DefaultTagPalette.defaultEntry.hex,
            )
            addTagToTask(taskId, tag.id)
        }
    }

    /**
     * Phase 34：按名字找清单（标题里的 `~学习`）。
     *
     * 找不到就**新建**一个 —— [CreateTaskListUseCase] 按规范化名去重，
 * 所以 `~学习` 写两次也只会有一条清单（与清单页 resolveListIdByName 同一口径）。
     */
    private suspend fun resolveListIdByName(name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            // 先在已知清单里找（按显示名，大小写不敏感）
            val existing = _uiState.value.taskLists.firstOrNull {
                it.displayName.equals(trimmed, ignoreCase = true)
            }
            existing?.id ?: createTaskList(displayName = trimmed)
        }.getOrNull()
    }

    fun delete() {
        if (isNew) return
        viewModelScope.launch {
            try {
                val task = Task(id = taskId, title = _uiState.value.title)
                deleteTask(task)
                cancelReminder(taskId)
                updateEditorState { it.copy(isSaved = true) }
            } catch (e: Exception) {
                updateEditorState { it.copy(errorMessage = e.message ?: "删除失败") }
            }
        }
    }

    fun clearError() {
        updateEditorState { it.copy(errorMessage = null) }
    }

    // ===== Phase 5b：通知权限申请 =====

    /**
     * Composable 监听 [TaskEditUiState.shouldRequestNotificationPermission] 时调用后立即清零，
     * 防止重组过程中重复弹权限框。
     *
     * Phase 5b: 改为 open 让 Compose UI 测试可以 override 加计数。
     */
    open fun consumeShouldRequestNotificationPermission() {
        updateEditorState { it.copy(shouldRequestNotificationPermission = false) }
    }

    /**
     * UI 端 rememberLauncherForActivityResult 的 onResult 回调。
     *
     * - [granted] == true  → 调度刚保存的任务
     * - [granted] == false → 任务已存；通过 errorMessage 提示「已保存但不会响铃」
     *
     * 任务在任何情况下都已经被 [UpsertTaskUseCase] 写入，拒绝权限只影响提醒，不丢数据。
     *
     * Phase 5b: 改为 open 让 Compose UI 测试可以 override。
     */
    open fun onPermissionResult(granted: Boolean) {
        consumeShouldRequestNotificationPermission()
        val task = pendingReminderTask
        pendingReminderTask = null
        if (task == null) return
        if (granted) {
            viewModelScope.launch {
                scheduleReminder(task)
                updateEditorState { it.copy(isSaved = true) }
            }
        } else {
            updateEditorState {
                it.copy(
                    errorMessage = "已保存任务，但通知权限未开启，将不会响铃",
                    isSaved = true,
                )
            }
        }
    }
}
