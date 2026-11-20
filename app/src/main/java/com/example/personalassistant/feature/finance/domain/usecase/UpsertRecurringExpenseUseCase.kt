package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import com.example.personalassistant.feature.finance.domain.util.RecurringExpenseSchedule
import javax.inject.Inject

/**
 * Phase 30 记账改造：新增 / 修改固定支出
 *
 * ## 校验放在这一层
 *
 * Mapper 只做字段对应、不做业务校验（见 `FinanceMappers` 的类注释），
 * 所以「名称不能空 / 金额必须为正 / 几号必须在 1-31」这些规则统一在这里拦。
 * 拦在这里而不是 UI 层：UI 只是入口，规则要跟着数据走。
 *
 * @return 落库后的 id
 */
class UpsertRecurringExpenseUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(expense: RecurringExpense): Long {
        require(expense.name.isNotBlank()) { "固定支出名称不能为空" }
        require(expense.amount > 0.0) { "固定支出金额必须大于 0" }
        require(expense.categoryId > 0L) { "固定支出必须选一个分类" }
        val clampedDay = RecurringExpenseSchedule.clampDayOfMonth(expense.dayOfMonth)
        return repository.upsertRecurringExpense(
            expense.copy(
                name = expense.name.trim(),
                dayOfMonth = clampedDay,
            ),
        )
    }
}
