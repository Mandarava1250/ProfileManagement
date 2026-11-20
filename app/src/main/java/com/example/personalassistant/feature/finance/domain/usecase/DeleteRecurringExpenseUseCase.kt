package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * Phase 30 记账改造：删除固定支出
 *
 * ⚠️ **已生成的流水不会被动** —— 房租已经在账本上的那几笔是既成事实，
 * 删掉登记只是「以后不再自动生成」。
 */
class DeleteRecurringExpenseUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(id: Long) {
        repository.deleteRecurringExpense(id)
    }
}
