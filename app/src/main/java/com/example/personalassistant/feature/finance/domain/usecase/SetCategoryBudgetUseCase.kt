package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * 设置某个分类在某月的预算额度（Phase 30 记账改造 · 分类预算）
 *
 * ## 为什么单独一个 UseCase 而不是让 ViewModel 直接调 Repository
 *
 * 和本模块其它用例一样：**校验在这里做一次**，UI 层的 ViewModel 只负责收集输入。
 * 校验规则：
 * - 额度必须 **≥ 0**（负数预算没有意义 —— 它会让进度条算出负比例）
 * - 额度 **= 0** 视为「不设这个分类的预算」→ 直接清除该行
 *   （这样用户把输入框清成 0 就等于删掉这一条，不用再给一个「删除」按钮）
 */
class SetCategoryBudgetUseCase @Inject constructor(
    private val financeRepository: FinanceRepository,
) {
    /**
     * @param categoryId 分类 id
     * @param yearMonth 记账账期月（"yyyy-MM"）
     * @param amount 预算额度；0 表示清除该分类的预算
     * @throws IllegalArgumentException 额度为负数时抛出
     */
    suspend operator fun invoke(categoryId: Long, yearMonth: String, amount: Double) {
        require(amount >= 0.0) { "分类预算不能为负数：$amount" }
        if (amount == 0.0) {
            financeRepository.clearCategoryBudget(categoryId, yearMonth)
        } else {
            financeRepository.setCategoryBudget(categoryId, yearMonth, amount)
        }
    }
}
