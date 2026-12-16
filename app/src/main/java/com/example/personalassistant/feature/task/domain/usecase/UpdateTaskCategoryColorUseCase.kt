package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import javax.inject.Inject

/**
 * Phase 34：改分类颜色。
 *
 * 内置分类也允许改色 —— 与记账 / 日历侧同一口径
 * （内置分类是「不可删除」，不是「不可改」）。
 */
class UpdateTaskCategoryColorUseCase @Inject constructor(
    private val repository: TaskCategoryRepository,
) {
    suspend operator fun invoke(id: Long, colorHex: Long): Boolean =
        repository.updateColor(id, colorHex)
}
