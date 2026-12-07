package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import kotlinx.coroutines.flow.first
import java.time.YearMonth
import javax.inject.Inject

/**
 * 把上个月的分类额度**复制**到本月（Phase 32 G6）
 *
 * ## 为什么需要这个
 *
 * 分类额度是**按月存**的（`category_budgets` 的 `yearMonth` 列）。
 * 所以用户每个月都要把额度重新输一遍——上个月设了「餐饮 500」，
 * 这个月开始化的时候完全是空的。手动往重输一遍养成习惯性很不好。
 *
 * ## 语义：**只补本月没有的**
 *
 * - 上月有、本月也有 → **不动**（本月的是用户刚设的，覆盖掉就丢了他的输入）
 * - 上月有、本月没有 → 补上（这才是「沿用」的意思）
 *
 * 不做自动沿用（用户可能想每个月重新规划）——所以是**显式按钮**，不点就不动。
 */
class CopyPrevMonthCategoryBudgetsUseCase @Inject constructor(
    private val financeRepository: FinanceRepository,
) {
    /**
     * @param yearMonth 目标月（“yyyy-MM”）
     * @return 实际补上的条数（0 = 上月没有可沿用的或本月已经都有了）
     */
    suspend operator fun invoke(yearMonth: String): Int {
        val prevYearMonth = YearMonth.parse(yearMonth).minusMonths(1).toString()
        val prev = financeRepository.observeCategoryBudgets(prevYearMonth).first()
        if (prev.isEmpty()) return 0

        // 本月已经设过额度的分类 —— 这些不能被沿用覆盖
        val existing = financeRepository.observeCategoryBudgets(yearMonth).first()
            .map { it.categoryId }
            .toSet()

        var copied = 0
        prev.forEach { budget ->
            if (budget.categoryId !in existing) {
                financeRepository.setCategoryBudget(budget.categoryId, yearMonth, budget.amount)
                copied++
            }
        }
        return copied
    }
}
