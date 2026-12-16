package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.core.category.CategoryNaming
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import javax.inject.Inject

/**
 * Phase 34：重命名任务分类
 *
 * 规则与 [CreateTaskCategoryUseCase] 同款（复用 [CategoryNaming]）。
 *
 * 重名时返回 null —— UI 拿「已存在同名分类：X」的文案当场提示
 * （[CategoryNaming.validateName] 提供同一句文案）。
 */
class RenameTaskCategoryUseCase @Inject constructor(
    private val repository: TaskCategoryRepository,
) {
    suspend operator fun invoke(id: Long, newName: String): TaskCategory? {
        val validName = runCatching { CategoryNaming.requireValidName(newName) }
            .getOrNull() ?: return null

        val conflict = repository.findByName(validName)
        // 与别的分类重名 → 拒绝
        if (conflict != null && conflict.id != id) return null

        return repository.rename(id, validName)
    }
}
