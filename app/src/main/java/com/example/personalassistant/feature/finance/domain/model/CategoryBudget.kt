package com.example.personalassistant.feature.finance.domain.model

/**
 * 分类预算领域模型（Phase 30 记账改造 · 分类预算）
 *
 * 与 [MonthlyBudget]（总额度）是**并列**的两件事：
 * - [MonthlyBudget]：这个月总共能花多少
 * - 本模型：这个月某个分类能花多少
 *
 * 分类预算之和**不要求**等于总额度 —— 用户可以只给「餐饮」设额度，
 * 其余分类仍然受总额度约束。
 */
data class CategoryBudget(
    val id: Long = 0L,
    val accountId: Long,
    val categoryId: Long,
    /** 格式 "yyyy-MM"（记账账期月） */
    val yearMonth: String,
    /** 该分类该月的预算额度 */
    val amount: Double,
)
