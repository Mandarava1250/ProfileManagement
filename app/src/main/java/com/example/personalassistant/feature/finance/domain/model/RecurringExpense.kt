package com.example.personalassistant.feature.finance.domain.model

import com.example.personalassistant.feature.profile.data.local.AccountIds

/**
 * 固定支出（房租 / 会员费 / 话费这类每月自动发生的支出）的领域模型
 *
 * 与 [com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity] 字段一一对应
 * （去掉 ORM 注解 + 默认值简化）。
 *
 * - [dayOfMonth]：每月几号到期（1-31；**超出当月天数时取当月最后一天**）
 * - [enabled]：停用后不再生成新的流水（**已生成的流水不动**）
 * - [lastGeneratedYearMonth]：幂等水位线 —— 已生成到哪个账期月（"yyyy-MM"），null = 一次都没生成过
 */
data class RecurringExpense(
    val id: Long = 0L,
    val accountId: Long = AccountIds.DEFAULT_ACCOUNT_ID,
    val categoryId: Long,
    val name: String,
    val amount: Double,
    val dayOfMonth: Int,
    val enabled: Boolean = true,
    val lastGeneratedYearMonth: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)
