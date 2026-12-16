package com.example.personalassistant.feature.task.presentation.util

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Phase 34：全部分类的 ViewModel（NavHost 作用域）。
 *
 * ## 为什么需要它
 *
 * 分类列表要被**五个**散在三个 feature 里的地方读到（筛选面板 ×2 / 清单项编辑 /
 * 分类竖条 / 日历任务块）。它们都是 Composable，拿不到 Repository。
 *
 * 这个 VM 挂在 NavHost（Activity）作用域上 —— 与 [com.example.personalassistant.feature.calendar.presentation.CalendarViewModel]
 * 同一套做法：切页面不丢数据，分类一变就自动发射新列表。
 *
 * 拿到这份流之后由 [LocalTaskCategories] 往下传（见 [AppNavHost] 的注入点）。
 */
@HiltViewModel
class TaskCategoriesViewModel @Inject constructor(
    observeTaskCategories: ObserveTaskCategoriesUseCase,
) : ViewModel() {

    /** 全部分类（内置在前 + 用户自建的）。 */
    val categories: StateFlow<List<TaskCategory>> = observeTaskCategories()
        .stateIn(
            scope = viewModelScope,
            // 5 秒内的订阅者消失就停 —— 分类流是数据库查询，没人看时不该一直跑
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )
}
