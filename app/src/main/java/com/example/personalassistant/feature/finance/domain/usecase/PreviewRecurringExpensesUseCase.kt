package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.RecurringExpensePreview
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import com.example.personalassistant.feature.finance.domain.util.RecurringExpenseSchedule
import com.example.personalassistant.feature.settings.FinanceCutoffSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Phase 30 记账改造：固定支出的「下次生成」预览
 *
 * ## 为什么要单独一个 UseCase
 *
 * 预览要同时吃两样东西：**固定支出列表**（仓库）与**账期口径**（设置）。
 * 两者在不同的数据源里，所以这里把两条流 combine 起来再算 ——
 * 用户改了月截止日，预览会跟着变，不需要手动刷新。
 *
 * ## 停用的固定支出不进预览
 *
 * 停用 = 以后不会生成，预览里列出来只会误导用户。
 */
class PreviewRecurringExpensesUseCase @Inject constructor(
    private val repository: FinanceRepository,
    private val cutoffSettings: FinanceCutoffSettings,
) {
    operator fun invoke(
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Flow<List<RecurringExpensePreview>> = combine(
        repository.observeRecurringExpenses(),
        cutoffSettings.financeMonthCutoffDay,
        cutoffSettings.financeMonthCutoffFallbackDay,
        cutoffSettings.financeMonthCutoffEffectiveFrom,
    ) { expenses, cutoffDay, fallbackDay, effectiveFrom ->
        val policy = MonthCutoffPolicy(
            cutoffDay = cutoffDay,
            fallbackDay = fallbackDay,
            effectiveFromYm = effectiveFrom,
        )
        expenses.mapNotNull { expense ->
            val next = RecurringExpenseSchedule.nextDueDate(expense, policy, today, zone)
                ?: return@mapNotNull null
            RecurringExpensePreview(
                expense = expense,
                cycleYearMonth = next.first,
                dueDate = next.second,
            )
        }
    }
}
