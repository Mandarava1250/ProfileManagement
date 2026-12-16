package com.example.personalassistant.feature.task.presentation.search

import com.example.personalassistant.feature.task.domain.model.Task

/**
 * Phase 34：「搜索全部任务」页的 UI 状态。
 *
 * 与全局搜索的 [com.example.personalassistant.feature.globalsearch.presentation.GlobalSearchUiState]
 * 结构类似，但只装**任务**一种命中 —— 这一页就是「在所有任务里找东西」。
 */
data class TaskSearchUiState(
    /** 当前输入框文本 */
    val query: String = "",
    /** 命中的任务（已按最近更新倒序） */
    val results: List<Task> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
) {
    /** 有输入（去掉首尾空白后） */
    val hasQuery: Boolean get() = query.isNotBlank()

    /** 有输入但一条都没搜到 */
    val hasNoResults: Boolean get() = hasQuery && results.isEmpty() && !isLoading
}
