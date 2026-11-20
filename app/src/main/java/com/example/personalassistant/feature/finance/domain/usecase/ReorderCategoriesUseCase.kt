package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * Phase 30 记账改造：分类拖拽排序 UseCase。
 *
 * 语义：**组内**重排（支出组内排、收入组内排），落库时 `sortOrder`
 * 重新编号成组内连续的 `0,1,2,…`。
 *
 * @param orderedIds 该分组内**完整**的分类 id 顺序（新的顺序）
 */
class ReorderCategoriesUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(
        type: TransactionType,
        orderedIds: List<Long>,
    ): Result<Unit> = runCatching {
        repository.reorderCategories(type, orderedIds)
    }
}
