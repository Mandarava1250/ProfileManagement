package com.example.personalassistant.feature.task.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.di.DefaultDispatcher
import com.example.personalassistant.feature.task.domain.model.FilterExpression
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskDisplayPreferences
import com.example.personalassistant.feature.task.domain.model.TaskFilter
import com.example.personalassistant.feature.task.domain.model.TaskGroups
import com.example.personalassistant.feature.task.domain.model.TaskQuadrant
import com.example.personalassistant.feature.task.domain.model.TaskSort
import com.example.personalassistant.feature.task.domain.model.TaskViewMode
import com.example.personalassistant.feature.task.domain.model.toExpression
import com.example.personalassistant.feature.task.domain.repository.TaskDisplayRepository
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveAllTagsWithCountUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTasksByQuadrantUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTasksUseCase
import com.example.personalassistant.feature.task.domain.usecase.ToggleTaskCompleteUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 任务主页 ViewModel
 *
 * - Phase 3：观察仓库的 active + completed Flow，合并成分组结果
 * - Phase 4b：
 *   - 引入 filter / sort StateFlow（用户切换 chip / 排序菜单时更新）
 *   - 用 [ObserveTasksUseCase] 拿 filter+sort 后的全量任务流
 *   - 在 ViewModel 内调 [ObserveTasksByQuadrantUseCase.classify] 把 active/completed 分组（保留四象限 UI）
 *   - 维护"是否展开已完成"折叠区 + 排序菜单展开态
 *
 * Phase 6c：
 * - filter 切换到 [FilterExpression] 类型（保留 [TaskFilter] 兼容路径）
 * - 新增 `_selectedTagId` 状态：用户点顶部 tag chip 时切换
 * - 当 selectedTagId 非 null 时，filter 改为 `And(ByTag(id), currentFilter)`
 *   这样 filter 与 tag 共存（ActiveOnly + ByTag = 仅显示未完成且有该标签的任务）
 * - 同时观察 [ObserveAllTagsWithCountUseCase] 拿标签云，写入 uiState.tagsWithCount
 *
 * 实现要点：8 个 Flow 用 [combine] 的可变参数重载 `combine(vararg)` 合并。
 *
 * Phase 8b'：
 * - 注入 [TaskDisplayRepository]，把 aliases + viewMode + selectedQuadrant 合并到 uiState
 * - 暴露 `setAlias` / `setViewMode` / `selectQuadrant` 三个 action 给 UI
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TaskViewModel @Inject constructor(
    observeTasks: ObserveTasksUseCase,
    observeAllTagsWithCount: ObserveAllTagsWithCountUseCase,
    private val toggleTaskComplete: ToggleTaskCompleteUseCase,
    private val deleteTask: DeleteTaskUseCase,
    private val taskDisplayRepository: TaskDisplayRepository,
    @DefaultDispatcher private val computationDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _filter = MutableStateFlow<FilterExpression>(FilterExpression.ActiveOnly)
    private val _sort = MutableStateFlow(TaskSort.DEFAULT)
    private val _sortMenuExpanded = MutableStateFlow(false)
    private val _showCompleted = MutableStateFlow(false)

    /**
     * Phase 6c：当前选中的标签 id（null = 不过滤）
     */
    private val _selectedTagId = MutableStateFlow<Long?>(null)

    /**
     * 把当前 filter 与 selectedTagId 组合成 effective filter：
     * - tag == null 时直接用 filter
     * - tag != null 时用 And(ByTag(id), filter)
     */
    private val effectiveFilter = combine(_filter, _selectedTagId) { f, tid ->
        // Phase 14：ActiveOnly 不再在数据层过滤已完成 ——
        // 底部「已完成」折叠区要靠这些任务才有内容（分组那一步本来就会把 active / completed 分开）。
        val base = if (f is FilterExpression.ActiveOnly) FilterExpression.All else f
        if (tid == null) base
        else FilterExpression.And(FilterExpression.ByTag(tid), base)
    }

    /**
     * filter / sort 任一变化都触发最新任务流重订阅
     */
    private val tasksFlow = effectiveFilter
        .flatMapLatest { f -> _sort.flatMapLatest { s -> observeTasks(f, s) } }

    /**
     * Phase 6c：标签云流（独立发射，不参与任务流重订阅）。
     *
     * 单独抽出来避免 combine 泛型推导出问题（kotlinx-coroutines 的 combine
     * 要求所有 Flow 类型相同，最多 5 个泛型参数；超过需要分阶段合并）。
     */
    private val tagsWithCountFlow = observeAllTagsWithCount()

    /**
     * Phase 8b'：显示偏好（aliases + viewMode + selectedQuadrant）
     */
    private val displayPreferencesFlow = taskDisplayRepository.observe()

    val uiState: StateFlow<TaskUiState> = combine(
        // 第一阶段：合并 5 个核心流（任务流 + 4 个 UI 状态）
        tasksFlow,
        _showCompleted,
        _filter,
        _sort,
        _sortMenuExpanded,
    ) { tasks, showCompleted, filter, sort, sortMenuExpanded ->
        TasksBundle(tasks, showCompleted, filter, sort, sortMenuExpanded)
    }.let { bundleFlow ->
        // 第二阶段：合并 tags + selectedTagId + displayPreferences（统一为 Any?）
        combine(
            bundleFlow,
            tagsWithCountFlow,
            _selectedTagId,
            displayPreferencesFlow,
        ) { bundle, tags, selectedTagId, displayPrefs ->
            val active = bundle.tasks.filter { !it.isCompleted }
            val completed = bundle.tasks.filter { it.isCompleted }
            val groups = ObserveTasksByQuadrantUseCase.classify(active, completed)
            TaskUiState(
                isLoading = false,
                groups = groups,
                showCompleted = bundle.showCompleted,
                filter = bundle.filter,
                sort = bundle.sort,
                sortMenuExpanded = bundle.sortMenuExpanded,
                tagsWithCount = tags,
                selectedTagId = selectedTagId,
                // ===== Phase 8b' =====
                displayPreferences = displayPrefs,
                // ===== Phase 24 =====
                // 全局手动顺序（**不按象限过滤**）—— 拖拽排序靠它保住别象限里那些项的位置
                allActiveIds = active.map { it.id },
            )
        }
    }.flowOn(computationDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TaskUiState(),
    )

    /**
     * 第一阶段中间产物（不可变 data class，避免长参数列表污染代码可读性）。
     */
    private data class TasksBundle(
        val tasks: List<Task>,
        val showCompleted: Boolean,
        val filter: FilterExpression,
        val sort: TaskSort,
        val sortMenuExpanded: Boolean,
    )

    // ===== Actions =====

    fun setFilter(filter: FilterExpression) {
        _filter.value = filter
    }

    /**
     * Phase 6c 兼容：接旧 [TaskFilter] 的入口（由 UI 适配层 [TaskFilterBar] 调用）。
     *
     * 内部把 [TaskFilter] 转译成 [FilterExpression]（用顶层扩展函数 [TaskFilter.toExpression]）。
     */
    fun setFilter(filter: TaskFilter) {
        _filter.value = filter.toExpression()
    }

    fun setSort(sort: TaskSort) {
        _sort.value = sort
    }

    fun toggleSortMenu() {
        _sortMenuExpanded.value = !_sortMenuExpanded.value
    }

    fun dismissSortMenu() {
        _sortMenuExpanded.value = false
    }

    fun toggleComplete(id: Long, completed: Boolean) {
        viewModelScope.launch { toggleTaskComplete(id, completed) }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch { deleteTask(task) }
    }

    fun toggleShowCompleted() {
        _showCompleted.value = !_showCompleted.value
    }

    // ===== Phase 6c：tag 筛选 =====

    /**
     * 切换 tag 筛选状态：
     * - 已选中该 tag：取消（tagId = null）
     * - 未选中该 tag：应用（tagId = id）
     */
    fun toggleTagFilter(tagId: Long) {
        _selectedTagId.value = if (_selectedTagId.value == tagId) null else tagId
    }

    /** 清空 tag 筛选 */
    fun clearTagFilter() {
        _selectedTagId.value = null
    }

    // ===== Phase 8b'：显示偏好 =====

    /**
     * 改写某象限的展示别名（持久化）
     */
    fun setAlias(quadrant: TaskQuadrant, alias: String) {
        viewModelScope.launch {
            taskDisplayRepository.setAlias(quadrant, alias)
        }
    }

    /**
     * 切换视图模式（持久化）
     *
     * - 切到 [TaskViewMode.ALL]：selectedQuadrant 保持不变（不影响展示）
     * - 切到 [TaskViewMode.BY_QUADRANT]：若 selectedQuadrant 为 null，强制回落到 P1（最常用）
     * - 切到 [TaskViewMode.MATRIX]：不动 selectedQuadrant（矩阵不依赖它）；
     *   持久化层会在模式 != BY_QUADRANT 时自动不读该值（见 TaskDisplayRepositoryImpl.parseSelected）
     */
    fun setViewMode(mode: TaskViewMode) {
        viewModelScope.launch {
            taskDisplayRepository.setViewMode(mode)
            if (mode == TaskViewMode.BY_QUADRANT) {
                val current = displayPreferencesFlow.first()
                if (current.selectedQuadrant == null) {
                    taskDisplayRepository.selectQuadrant(TaskQuadrant.P1)
                }
            }
        }
    }

    /**
     * 选中某象限（[TaskViewMode.BY_QUADRANT] 时生效）
     */
    fun selectQuadrant(quadrant: TaskQuadrant) {
        viewModelScope.launch {
            // 同时切到 BY_QUADRANT 模式 + 选中该象限（一次调用更直观）
            taskDisplayRepository.setViewMode(TaskViewMode.BY_QUADRANT)
            taskDisplayRepository.selectQuadrant(quadrant)
        }
    }

    /**
     * 回到「全部」视图（清空 viewMode 与 selectedQuadrant）
     */
    fun showAll() {
        viewModelScope.launch {
            taskDisplayRepository.setViewMode(TaskViewMode.ALL)
            taskDisplayRepository.selectQuadrant(null)
        }
    }

    /**
     * 切到「矩阵视图 / 2×2 分组」（Phase 8final G2，持久化）
     *
     * 与 [showAll] 的差异只在 viewMode：数据仍是同一份 [TaskGroups]，
     * 不重新分类、不影响 selectedQuadrant（矩阵不用它）。
     */
    fun showMatrix() {
        viewModelScope.launch {
            taskDisplayRepository.setViewMode(TaskViewMode.MATRIX)
        }
    }
}
