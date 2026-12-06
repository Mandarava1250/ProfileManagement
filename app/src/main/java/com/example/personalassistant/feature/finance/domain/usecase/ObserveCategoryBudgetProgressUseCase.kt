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
 * 输出 = 该月**全量支出分类**，每个分类一行「已花 / 预算」。
 *
 * ## 为什么是「全量支出分类」而不是「设了预算的分类」（Phase 32 G1）
 *
 * 以前这里只输出**设了额度**的分类（[CategoryBudgetProgress.budgetAmount] 非空的那批）。
 * 上层拿这个列表去和「全量支出分类」做 map，凡是没匹配上的就取 `?: 0L` 当已花 ——
 * 于是**用户实际花了 300 元的分类，预算页显示「已花 ¥0.00」**。
 *
 * 那不是「没设额度」的语义，是**数据缺失被静默补成 0**：用户看到的是一份失真的账。
 * 所以这里改成：**以全量支出分类为基底**，每个分类都带上真实的已花金额；
 * 设了额度的再额外带上额度（[CategoryBudgetProgress.budgetAmount] 为 null = 没设额度）。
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
            // 额度按分类 id 建索引：同一分类同一月只有一行（表上有 UNIQUE 约束）
            val budgetByCategoryId = budgets.associateBy { it.categoryId }
            // 基底 = 全量支出分类（收入/转账分类不给设额度 —— 那不叫「花」）
            expenseCategories.map { category ->
                CategoryBudgetProgress(
                    categoryId = category.id,
                    categoryName = category.name,
                    // 没设额度 = null（不是 0 元 —— 0 在 SetCategoryBudgetUseCase 里表示「清除」）
                    budgetAmount = budgetByCategoryId[category.id]?.amount,
                    // 已花是**真实值**：这个分类本月确实花了多少
                    spentAmount = spentByCategory[category.id] ?: 0L,
                )
            }
        }
}
