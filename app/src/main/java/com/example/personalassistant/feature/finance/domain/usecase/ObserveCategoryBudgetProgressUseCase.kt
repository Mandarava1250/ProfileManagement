package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.model.CategoryBudgetProgress
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/**
 * 观察某月的**分类预算进度**（Phase 30 记账改造 · 分类预算）
 *
 * 输出 = 该月设了预算的分类，每个分类一行「已花 / 预算」。
 *
 * ## 为什么只列「设了预算」的分类
 *
 * 用户没设预算的分类不该出现在这里 —— 那等于凭空多出一堆「餐饮 0 元」的空行，
 * 看起来像 bug 而不是功能。（要新建预算时，UI 层用
 * `FinanceRepository.observeCategoriesByType(EXPENSE)` 拿全量支出分类。）
 *
 * ## 「已花」的口径
 *
 * 来自 `FinanceRepository.observeExpenseByCategory`，其 SQL 写死 `type = 0` ——
 * **只算支出**，收入与转账都不算。口径在数据层锁死，这里不再二次过滤。
 *
 * ## 金额单位：分（Phase 31 3.3）
 *
 * [CategoryBudgetProgress.budgetAmount] / [CategoryBudgetProgress.spentAmount] 都是
 * **整数分**，`observeExpenseByCategory` 返回的 Map 也是分。
 * 所以「这个分类本月没花钱」的默认值必须是 `0L` 而不是 `0.0` ——
 * 写成 `0.0` 会让 elvis 两支类型不一致（`Long?` / `Double`），推断成 `Any`，
 * 构造参数就再也传不进去了。
 */
class ObserveCategoryBudgetProgressUseCase @Inject constructor(
    private val financeRepository: FinanceRepository,
) {
    /**
     * @param yearMonth 记账账期月（"yyyy-MM"）
     */
    operator fun invoke(yearMonth: String): Flow<List<CategoryBudgetProgress>> =
        combine(
            financeRepository.observeCategoryBudgets(yearMonth),
            financeRepository.observeExpenseByCategory(yearMonth),
            financeRepository.observeCategoriesByType(TransactionType.EXPENSE),
        ) { budgets, spentByCategory, expenseCategories ->
            val nameById = expenseCategories.associate { it.id to it.name }
            budgets.map { budget ->
                CategoryBudgetProgress(
                    categoryId = budget.categoryId,
                    categoryName = nameById[budget.categoryId].orEmpty(),
                    budgetAmount = budget.amount,
                    spentAmount = spentByCategory[budget.categoryId] ?: 0L,
                )
            }
        }
}
