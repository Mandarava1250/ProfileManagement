package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * 分类候选：内置预设 + 已经在任务里用过的自定义分类。
 *
 * 任务分类是自由文本（`tasks.category`），用户可以自己新建 ——
 * 这个用例负责把「用过的分类」捞出来并进候选列表，
 * 免得用户每建一个任务都得重新手打一遍分类名。
 */
open class ObserveTaskCategoriesUseCase @Inject constructor(
    private val repository: TaskRepository,
) {
    open operator fun invoke(): Flow<List<TaskCategory>> =
        repository.observeDistinctCategories().map { used ->
            TaskCategory.candidates(used)
        }
}
