package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Phase 34：分类候选 = `task_categories` 表 + 兜底的「任务里用过的分类名」。
 *
 * ## 两路合并的原因
 *
 * 主路径是 `task_categories` 表（分类有名字 + 颜色 + 可管理）。
 * 但 `tasks.category` 那一列**继续存名字**（见 [TaskCategory] 的 KDoc），
 * 所以可能存在「任务上挂着某个分类名，但它还没进 `task_categories` 表」的情况：
 * - 备份恢复的旧数据（Phase 34 之前建的分类）
 * - 用户在别的入口手写了分类名
 *
 * 这两种都不该「看不见」—— 所以用 [TaskRepository.observeDistinctCategories] 兜底并进来。
 * 兜底项没有专属颜色（用 [TaskCategory.CUSTOM_COLOR_HEX] 中性色）。
 */
open class ObserveTaskCategoriesUseCase @Inject constructor(
    private val categoryRepository: TaskCategoryRepository,
    private val repository: TaskRepository,
) {
    open operator fun invoke(): Flow<List<TaskCategory>> =
        combine(
            categoryRepository.observeAll(),
            repository.observeDistinctCategories(),
        ) { registered, usedNames ->
            val known = registered.map { it.name }.toSet()
            // 兜底：任务里用过、但还没登记进表的分类名
            val unregistered = usedNames
                .map { it.trim() }
                .filter { it.isNotEmpty() && it !in known }
                .distinct()
            if (unregistered.isEmpty()) {
                registered
            } else {
                registered + TaskCategory.candidates(unregistered)
                    .filter { it.name in unregistered }
            }
        }
}
