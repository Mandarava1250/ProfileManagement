package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * Phase 30 记账改造：启停固定支出
 *
 * 停用只是「以后不再生成」，**已生成的流水不动**；
 * 重新启用后从下一个未生成的账期继续（幂等水位线一直保留着）。
 */
class SetRecurringExpenseEnabledUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(id: Long, enabled: Boolean) {
        repository.setRecurringExpenseEnabled(id, enabled)
    }
}
