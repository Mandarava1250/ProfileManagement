package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import javax.inject.Inject

/**
 * Phase 34：删除任务分类
 *
 * - 内置分类不可删（返回 false）—— 与记账 / 日历侧同一口径
 * - 挂在它上面的任务**置空分类**，不删任务
 */
class DeleteTaskCategoryUseCase @Inject constructor(
    private val repository: TaskCategoryRepository,
) {
    suspend operator fun invoke(id: Long): Boolean = repository.delete(id)
}
