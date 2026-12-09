package com.example.personalassistant.feature.task.presentation.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.holiday.model.HolidayStrategy
import com.example.personalassistant.core.notification.NotificationPermissionRequester
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.RepeatType
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.domain.usecase.CancelReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.GetTaskWithSubTasksUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskListsUseCase
import com.example.personalassistant.feature.task.domain.usecase.ScheduleReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpsertTaskUseCase
import com.example.personalassistant.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/** 一小时的毫秒数 —— 设开始时间时自动补一个默认时长（Phase 33） */
private const val ONE_HOUR_MILLIS = 60L * 60L * 1000L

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
    private val notificationPermissionRequester: NotificationPermissionRequester,
    // Phase 33：分类候选（预设 + 已用过的自定义分类）与清单列表
    private val observeTaskCategories: ObserveTaskCategoriesUseCase,
    private val observeTaskLists: ObserveTaskListsUseCase,
) : ViewModel() {

    private val taskId: Long = savedStateHandle.get<Long>(Screen.EditTask.ARG_TASK_ID) ?: -1L
    private val isNew: Boolean = taskId <= 0L

    /**
     * Phase 33：日历带过来的选中日期（当天 00:00 时间戳）。
     *
     * 只有从日历进来时才有值 —— 有值就预填 09:00-10:00 的日程时段；
     * 从任务模块进来则保持「普通待办」。
     */
    private val initialDate: Long? =
        savedStateHandle.get<Long>(Screen.EditTask.ARG_DATE)?.takeIf { it > 0L }

    /**
     * Phase 5b: 改 `protected` 让单测 / 仪表测试能 fork VM 子类喂初始 state。
     * - 生产代码（HiltViewModel）行为不变：UI 仍只通过 [uiState] 读
     * - Fake 子类在 init { _uiState.value = ... } 直接覆盖
     */
    protected val _uiState = MutableStateFlow(TaskEditUiState(isNew = isNew))
    val uiState: StateFlow<TaskEditUiState> = _uiState.asStateFlow()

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

    init {
        // Phase 33：分类候选 —— 内置预设 + 已经在任务里用过的自定义分类。
        // 之前 categoryChips 是个永远没人赋值的死字段（只有 4 个写死预设）。
        viewModelScope.launch {
            observeTaskCategories().collect { categories ->
                _uiState.update { state ->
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
                _uiState.update { it.copy(taskLists = lists.map { entry -> entry.list }) }
            }
        }
        if (isNew) {
            _uiState.update { state ->
                // Phase 33：从日历进来 → 预填当天 09:00-10:00 的日程时段
                val range = initialDate?.let { dayStart ->
                    val zone = ZoneId.systemDefault()
                    val date = Instant.ofEpochMilli(dayStart).atZone(zone).toLocalDate()
                    val start = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
                    val end = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
                    start to end
                }
                state.copy(
                    isLoading = false,
                    startAt = range?.first,
                    endAt = range?.second,
                )
            }
        } else {
            viewModelScope.launch {
                val result = getTaskWithSubTasks(taskId)
                if (result == null) {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = "任务不存在")
                    }
                    return@launch
                }
                // Phase 31：记住原任务，save() 时从它 copy（保住 UI 不编辑的字段）
                loadedTask = result.task
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        title = result.task.title,
                        description = result.task.description.orEmpty(),
                        priority = result.task.priority,
                        dueDate = result.task.dueDate,
                        subTasks = result.subTasks,
                        category = result.task.category,
                        // Phase 4b：从 repeatType + repeatDays 共同还原 RepeatRule
                        repeatRule = RepeatRule.fromRepeatType(
                            result.task.repeatType,
                            customDays = RepeatRule.parseDaysString(result.task.repeatDays),
                        ),
                        reminderTime = result.task.reminderTime,
                        // Phase 8 Sub-step 8：节假日策略落库字段加载
                        holidayStrategy = result.task.holidayStrategy,
                        // Phase 33：归属清单
                        listId = result.task.listId,
                        // Phase 33：日程时段（起止都有值 = 日历里的日程块）
                        startAt = result.task.startAt,
                        endAt = result.task.endAt,
                    )
                }
            }
        }
    }

    // ===== 文本字段 =====

    fun onTitleChange(value: String) {
        _uiState.update {
            it.copy(title = value, titleError = if (value.isBlank()) "标题不能为空" else null)
        }
    }

    fun onDescriptionChange(value: String) {
        _uiState.update { it.copy(description = value) }
    }

    // ===== 优先级 =====

    fun onPriorityChange(priority: TaskPriority) {
        _uiState.update { it.copy(priority = priority) }
    }

    // ===== 截止日期 =====

    fun toggleDatePicker() {
        _uiState.update { it.copy(showDatePicker = !it.showDatePicker) }
    }

    fun onDateSelected(dateMillis: Long?) {
        _uiState.update { it.copy(dueDate = dateMillis, showDatePicker = false) }
    }

    fun clearDueDate() {
        _uiState.update { it.copy(dueDate = null) }
    }

    // ===== 分类 =====

    fun onCategoryChange(categoryName: String?) {
        _uiState.update { it.copy(category = categoryName, showCategorySheet = false) }
    }

    /**
     * Phase 33：用户新建了一个分类。
     *
     * 分类是自由文本（`tasks.category`），新建出来的名字直接写进任务 ——
     * 不需要建分类表，也不需要先落库（分类随任务一起存）。
     * 这里顺手把候选列表也补上，省得用户下次还得重打一遍。
     */
    fun onCategoryCreate(categoryName: String) {
        val trimmed = categoryName.trim()
        if (trimmed.isEmpty()) return
        _uiState.update { state ->
            state.copy(
                category = trimmed,
                showCategorySheet = false,
                // 用同一份合并逻辑重建候选 —— 去重 + 配色都在 TaskCategory.candidates 里
                categoryChips = TaskCategory.candidates(
                    state.categoryChips.map { it.name } + trimmed
                ),
            )
        }
    }

    fun toggleCategorySheet() {
        _uiState.update { it.copy(showCategorySheet = !it.showCategorySheet) }
    }

    // ===== 所属清单（Phase 33）=====

    fun toggleListPicker() {
        _uiState.update { it.copy(showListPicker = !it.showListPicker) }
    }

    fun onListChange(listId: Long) {
        _uiState.update { it.copy(listId = listId, showListPicker = false) }
    }

    // ===== 日程时段（Phase 33：吸收原「新建事件」的能力）=====

    fun toggleStartPicker() {
        _uiState.update { it.copy(showStartPicker = !it.showStartPicker) }
    }

    fun toggleEndPicker() {
        _uiState.update { it.copy(showEndPicker = !it.showEndPicker) }
    }

    /**
     * 设开始时间。
     *
     * 还没设结束时间（或结束早于开始）时自动补一个「开始 + 1 小时」——
     * 只填一半的话日历上不占时段（跟日历侧 `SetTaskTimeRangeUseCase` 同一口径）。
     */
    fun onStartAtChange(millis: Long?) {
        _uiState.update { state ->
            val start = millis
            val end = when {
                start == null -> null
                state.endAt == null || state.endAt <= start -> start + ONE_HOUR_MILLIS
                else -> state.endAt
            }
            state.copy(startAt = start, endAt = end, showStartPicker = false)
        }
    }

    fun onEndAtChange(millis: Long?) {
        _uiState.update { it.copy(endAt = millis, showEndPicker = false) }
    }

    /** 清除时段 → 退回普通待办 */
    fun clearTimeRange() {
        _uiState.update { it.copy(startAt = null, endAt = null) }
    }

    // ===== 重复规则 =====

    fun onRepeatRuleChange(rule: RepeatRule) {
        _uiState.update { it.copy(repeatRule = rule, showRepeatRuleSheet = false) }
    }

    fun toggleRepeatRuleSheet() {
        _uiState.update { it.copy(showRepeatRuleSheet = !it.showRepeatRuleSheet) }
    }

    // ===== 提醒 =====

    fun onReminderChange(millis: Long?) {
        _uiState.update { it.copy(reminderTime = millis, showReminderPicker = false) }
    }

    fun clearReminder() {
        _uiState.update { it.copy(reminderTime = null) }
    }

    fun toggleReminderPicker() {
        _uiState.update { it.copy(showReminderPicker = !it.showReminderPicker) }
    }

    // ===== Phase 8 Sub-step 8：节假日策略 =====

    /**
     * 用户在 UI 上 4 选 1 切换 [HolidayStrategy]
     *
     * 注意：当 [TaskEditUiState.isHolidayStrategyEnabled] == false（非重复任务）时,
     * UI 应当禁用控件,这里仍允许设置值,但不会影响实际行为。
     */
    fun onHolidayStrategyChange(strategy: HolidayStrategy) {
        _uiState.update { it.copy(holidayStrategy = strategy) }
    }

    // ===== 子清单 =====

    fun onNewSubTaskInputChange(value: String) {
        _uiState.update { it.copy(newSubTaskInput = value) }
    }

    fun addSubTask() {
        val title = _uiState.value.newSubTaskInput.trim()
        if (title.isEmpty()) return
        val item = Task(
            parentTaskId = if (isNew) null else taskId,
            title = title,
            manualOrder = _uiState.value.subTasks.size.toLong(),
        )
        _uiState.update {
            it.copy(
                subTasks = it.subTasks + item,
                newSubTaskInput = "",
            )
        }
    }

    fun toggleSubTaskComplete(id: Long) {
        _uiState.update { state ->
            state.copy(
                subTasks = state.subTasks.map { item ->
                    if (item.id == id) item.copy(isCompleted = !item.isCompleted) else item
                },
            )
        }
    }

    fun deleteSubTask(id: Long) {
        _uiState.update { state ->
            state.copy(subTasks = state.subTasks.filter { it.id != id })
        }
    }

    // ===== 保存 / 删除 =====

    fun save() {
        val state = _uiState.value
        if (state.title.isBlank()) {
            _uiState.update { it.copy(titleError = "标题不能为空") }
            return
        }
        viewModelScope.launch {
            try {
                val (repeatType, customDays) = RepeatRule.toRepeatType(state.repeatRule)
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
                        title = state.title.trim(),
                        description = state.description.takeIf { it.isNotBlank() },
                        priority = state.priority,
                        dueDate = state.dueDate,
                        category = state.category,
                        reminderTime = state.reminderTime,
                        repeatType = repeatType,
                        // Phase 4b：把 CustomWeekdays 序列化为 "MON,..." 字符串，让自定义星期真持久化
                        repeatDays = RepeatRule.formatDaysString(customDays),
                        // Phase 8 Sub-step 8：节假日处理策略落库
                        holidayStrategy = state.holidayStrategy,
                        // Phase 33：归属清单（用户可能在表单里改了）
                        listId = state.listId ?: base.listId,
                        // Phase 33：日程时段（起止都有才算日程）
                        startAt = if (hasRange) state.startAt else null,
                        endAt = if (hasRange) state.endAt else null,
                        // updatedAt 刷新（内容确实变了）；createdAt **保持原值**
                        updatedAt = System.currentTimeMillis(),
                    )
                } else {
                    Task(
                        id = 0L,
                        title = state.title.trim(),
                        description = state.description.takeIf { it.isNotBlank() },
                        priority = state.priority,
                        dueDate = state.dueDate,
                        category = state.category,
                        reminderTime = state.reminderTime,
                        repeatType = repeatType,
                        repeatDays = RepeatRule.formatDaysString(customDays),
                        holidayStrategy = state.holidayStrategy,
                        // Phase 33：归属清单（默认收集箱，可由用户在表单里改）
                        listId = state.listId ?: TaskList.INBOX_ID,
                        // Phase 33：日程时段（起止都有才算日程）
                        startAt = if (hasRange) state.startAt else null,
                        endAt = if (hasRange) state.endAt else null,
                    )
                }
                val newRowId = upsertTask(task, state.subTasks)
                val savedTask = task.copy(id = newRowId)
                // Phase 5b：按 reminder + 权限分三路调度
                handleReminderAfterSave(savedTask)
                _uiState.update { it.copy(isSaved = true) }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(titleError = e.message ?: "保存失败") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "保存失败") }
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
    private fun handleReminderAfterSave(task: Task) {
        if (task.reminderTime == null) {
            viewModelScope.launch { scheduleReminder(task) }
            return
        }
        viewModelScope.launch {
            if (notificationPermissionRequester.isGranted()) {
                scheduleReminder(task)
            } else {
                pendingReminderTask = task
                _uiState.update {
                    it.copy(shouldRequestNotificationPermission = true)
                }
            }
        }
    }

    fun delete() {
        if (isNew) return
        viewModelScope.launch {
            try {
                val task = Task(id = taskId, title = _uiState.value.title)
                deleteTask(task)
                cancelReminder(taskId)
                _uiState.update { it.copy(isSaved = true) }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "删除失败") }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    // ===== Phase 5b：通知权限申请 =====

    /**
     * Composable 监听 [TaskEditUiState.shouldRequestNotificationPermission] 时调用后立即清零，
     * 防止重组过程中重复弹权限框。
     *
     * Phase 5b: 改为 open 让 Compose UI 测试可以 override 加计数。
     */
    open fun consumeShouldRequestNotificationPermission() {
        _uiState.update { it.copy(shouldRequestNotificationPermission = false) }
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
            viewModelScope.launch { scheduleReminder(task) }
        } else {
            _uiState.update {
                it.copy(errorMessage = "已保存任务，但通知权限未开启，将不会响铃")
            }
        }
    }
}
