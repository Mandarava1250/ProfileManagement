package com.example.personalassistant.feature.task.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Phase 34：「搜索全部任务」ViewModel。
 *
 * 做法与全局搜索（[com.example.personalassistant.feature.globalsearch.presentation.GlobalSearchViewModel]）
 * 一致：输入流 debounce 250ms → flatMapLatest 只跑最新一次 → stateIn。
 *
 * ## 排序
 *
 * 走 [TaskRepository.searchTasksByRecency] —— 按 `updatedAt DESC`（新 → 旧）。
 * 需求是「从最新到最久排序」，而「最新」取**最后更新时间**而不是创建时间：
 * 搜索场景里用户找的是「我刚弄过的那条」。
 */
@HiltViewModel
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class TaskSearchViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
) : ViewModel() {

    private val _queryFlow = MutableStateFlow("")

    val uiState: StateFlow<TaskSearchUiState> = _queryFlow
        .debounce(DEBOUNCE_MS)
        .distinctUntilChanged()
        .flatMapLatest { rawQuery ->
            if (rawQuery.isBlank()) {
                // 空查询短路 —— 省掉一次全表扫描
                flowOf(TaskSearchUiState(query = rawQuery, isLoading = false))
            } else {
                // ⚠️ 传**裸关键字** —— 转义与 `%` 包装由 Repository 层做
                // （[TaskRepositoryImpl.searchTasksByRecency] 内部调 LikeEscape.contains）。
                // 在这里再包一次就会包成 `%%keyword%%`，转义也跟着做两遍。
                taskRepository.searchTasksByRecency(rawQuery.trim())
                    .map { tasks ->
                        TaskSearchUiState(
                            query = rawQuery,
                            results = tasks,
                            isLoading = false,
                        )
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = TaskSearchUiState(),
        )

    /** 用户输入新关键字（UI 的 onValueChange 调它）。 */
    fun onQueryChange(newQuery: String) {
        _queryFlow.value = newQuery
    }

    /** 清空输入框（点 ✕ 图标）。 */
    fun clearQuery() {
        _queryFlow.value = ""
    }

    companion object {
        /** 输入防抖：250ms 避免每键一查 */
        private const val DEBOUNCE_MS = 250L

        /** UI 离屏 5s 后停止上游 Flow（省 IO） */
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
