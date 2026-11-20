package com.example.personalassistant.feature.finance.domain.model

import java.time.LocalDate

/**
 * Phase 30 记账改造：固定支出的「下次生成」预览
 *
 * 管理页用它回答用户的问题：「我登记的这些固定支出，下次会自动记在哪天？」
 *
 * @param expense 固定支出本体
 * @param cycleYearMonth 下次生成所属的**账期月**
 * @param dueDate 下次生成的日期（到期日）
 */
data class RecurringExpensePreview(
    val expense: RecurringExpense,
    val cycleYearMonth: String,
    val dueDate: LocalDate,
)
