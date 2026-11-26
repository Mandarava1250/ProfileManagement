package com.example.personalassistant.feature.finance.domain.model

/**
 * 分类预算进度（Phase 30 记账改造 · 分类预算）
 *
 * 一个分类在某个月的「已花 / 预算」快照。
 *
 * ## 「已花」的口径
 *
 * [spentAmount] **只统计支出**（`transactions.type = 0`）：
 * - 收入（type=1）不算 —— 收入不是「花掉的钱」
 * - 转账（type=2 转出 / type=3 转入）不算 —— 转账只是钱在账户间搬家，
 *   本账户的转账分类不会出现在支出分类里，但口径上仍要写死「只算支出」，
 *   免得以后有人加新流水类型时把它算进来。
 *
 * 这个口径与 `FinanceDao.getExpenseByCategory` 的 SQL 完全一致（那里写死了 `type = 0`）。
 */
data class CategoryBudgetProgress(
    val categoryId: Long,
    /** 分类名（找不到时为空串 —— 分类被删后预算行由外键 CASCADE 清掉，正常不会发生） */
    val categoryName: String,
    /** 该分类该月的预算额度 */
    val budgetAmount: Long,
    /** 该分类该月已支出（只算支出） */
    val spentAmount: Long,
) {
    /**
     * 已用比例（可 > 1 = 超支）
     *
     * 预算 ≤ 0 时返回 0 —— 与 `BudgetProgress.ratio` 同一套保护，避免除零后显示 NaN%。
     */
    val ratio: Double
        get() = if (budgetAmount <= 0L) 0.0 else spentAmount.toDouble() / budgetAmount.toDouble()

    /** 进度条填充比例（钳制到 0..1，条形本身不会溢出） */
    val clampedRatio: Float get() = ratio.coerceIn(0.0, 1.0).toFloat()

    /** 百分比文案（超支时可能 > 100%） */
    val percentText: String get() = "${(ratio * 100).toInt()}%"

    /** 剩余预算（超支为负） */
    val remaining: Long get() = budgetAmount - spentAmount

    /** 是否超支 */
    val isOverBudget: Boolean get() = spentAmount > budgetAmount
}
