package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.core.category.CategoryNaming
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import javax.inject.Inject

/**
 * Phase 34：新建任务分类
 *
 * 名字规则**复用** [CategoryNaming]（与记账 / 日历同一份）：
 * - 不能为空 / 纯空白
 * - 同一分组内不能重名（任务分类只有一组 → 等价于全局唯一）
 */
class CreateTaskCategoryUseCase @Inject constructor(
    private val repository: TaskCategoryRepository,
) {
    /**
     * @param name 用户输入的分类名
     * @param colorHex ARGB 颜色值
     * @return 建好的分类；名字非法 → null
     */
    suspend operator fun invoke(name: String, colorHex: Long): TaskCategory? {
        val validName = runCatching { CategoryNaming.requireValidName(name) }
            .getOrNull() ?: return null

        // 已经有同名分类 → 复用它（重复建同一个分类没什么意义）
        val existing = repository.findByName(validName)
        if (existing != null) return existing

        return repository.create(
            TaskCategory(
                id = 0L,
                name = validName,
                colorHex = colorHex,
            )
        )
    }
}
