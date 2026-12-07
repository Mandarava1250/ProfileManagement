package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.core.category.CategoryNaming
import com.example.personalassistant.core.category.DuplicateCategoryNameException
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * Phase 7a：新增/更新分类 UseCase
 *
 * - 校验 name 非空（[CategoryNaming.requireValidName]）
 * - id=0 时新增，id>0 时更新
 * - **重名校验**（Phase 32 C3）：同一个分组里不能有两个同名分类
 *
 * ## 为什么要补重名校验（Phase 32 C3）
 *
 * 日历那边一直有这条校验，记账这边一直没有 ——
 * 用户能在记账里建出两个都叫「餐饮」的分类，分类管理页上一片「餐饮」，
 * 根本分不清哪个是哪个，记账时选哪个全靠记性。
 *
 * 现在两边的规则都走 [CategoryNaming]（在 `core/category/`），口径一致。
 */
class UpsertCategoryUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(category: FinanceCategory): Long {
        val name = CategoryNaming.requireValidName(category.name)
        val trimmed = category.copy(name = name)
        // 重名校验：同一组（支出 / 收入）内名字唯一 —— 支出有「餐饮」、收入也有「餐饮」是允许的
        val existing = repository.findCategoryByName(trimmed.type, name)
        CategoryNaming.requireUniqueName(name, existing?.id, trimmed.id)
        return repository.upsertCategory(trimmed)
    }
}
