package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.core.category.CategoryNaming
import com.example.personalassistant.feature.calendar.domain.model.EventCategory
import com.example.personalassistant.feature.calendar.domain.repository.EventCategoryRepository
import javax.inject.Inject

/**
 * Phase 8 Sub-step 9：upsert 分类
 *
 * - id == 0 → insert，返回落库 id
 * - id > 0 → update
 * - 名称唯一性校验：与现有任一分类重名（且非自身）时拒绝
 */
class UpsertEventCategoryUseCase @Inject constructor(
    private val repository: EventCategoryRepository,
) {
    suspend operator fun invoke(category: EventCategory): Long {
        // Phase 32 C3：名字规则改走 core/category/CategoryNaming（与记账侧同一份）
        val trimmed = category.copy(name = CategoryNaming.requireValidName(category.name))

        // 重名校验：查找同名分类，若存在且不是自身 id → 拒绝
        val existing = repository.findByName(trimmed.name)
        CategoryNaming.requireUniqueName(trimmed.name, existing?.id, trimmed.id)

        return if (trimmed.id == 0L) {
            repository.insert(trimmed)
        } else {
            repository.update(trimmed)
            trimmed.id
        }
    }
}
