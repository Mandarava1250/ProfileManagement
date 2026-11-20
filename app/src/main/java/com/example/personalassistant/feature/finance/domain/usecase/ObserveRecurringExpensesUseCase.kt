package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Phase 30 记账改造：观察当前账户的固定支出列表
 *
 * 账户隔离同其它 observe* 方法：Repository 内部 flatMapLatest 到当前账户流，
 * 切账户自动换账本。
 */
class ObserveRecurringExpensesUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    operator fun invoke(): Flow<List<RecurringExpense>> = repository.observeRecurringExpenses()
}
