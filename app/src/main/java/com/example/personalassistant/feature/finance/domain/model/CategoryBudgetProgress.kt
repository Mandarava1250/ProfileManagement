package com.example.personalassistant.feature.finance.domain.model

/**
 * 分类预算进度（Phase 30 记账改造 · 分类预算）
 *
 * 一个分类在某个月的「已花 / 预算」快照。
 *
 * ## 覆盖**全量支出分类**（Phase 32 G1）
 *
 * [budgetAmount] 为 **null = 没设额度**，而不是「这个分类不存在」。
 *
 * 以前这份模型只输出**设了额度**的分类，于是上层把「没匹配到」一律当成
 * 「已花 0 元」—— 用户实际花了 300 元的分类，预算页却显示「已花 ¥0.00」。
 * 那不是「没设额度」的语义，是**数据缺失被静默补成 0**。
 *
 * 现在这份模型输出**当月全量支出分类**：每个分类都带真实的已花金额，
 * 设了额度的再额外带上额度。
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
    /**
     * 该分类该月的预算额度；**null = 没设额度**。
     *
     * ⚠️ 0 元不是「额度 0」而是「没设」—— [com.example.personalassistant.feature.finance.domain.usecase.SetCategoryBudgetUseCase]
     * 把 0 解释成「清除该分类的额度」，所以库里不会留下 0 元行。
     */
    val budgetAmount: Long?,
    /** 该分类该月已支出（只算支出） */
    val spentAmount: Long,
) {
    /**
     * 已用比例（可 > 1 = 超支）
     *
     * - **没设额度 → null**：没有额度就没有「比例」这回事，
     *   返回 0 会让上层误以为「设了 0 元额度且没花钱」。
     * - 额度 ≤ 0 → 0.0：除零保护（与 `BudgetProgress.ratio` 同一套）。
     */
    val ratio: Double?
        get() {
            val budget = budgetAmount ?: return null
            if (budget <= 0L) return 0.0
            return spentAmount.toDouble() / budget.toDouble()
        }

    /** 进度条填充比例（钳制到 0..1，条形本身不会溢出）；没设额度 → 0 */
    val clampedRatio: Float get() = (ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat()

    /** 百分比文案（超支时可能 > 100%）；没设额度 → null（UI 整块不显示） */
    val percentText: String? get() = ratio?.let { "${(it * 100).toInt()}%" }

    /** 剩余预算（超支为负）；没设额度 → null */
    val remaining: Long? get() = budgetAmount?.let { it - spentAmount }

    /**
     * 是否超支
     *
     * **没设额度 → false**：没有额度就不存在「超支」这回事
     * （没设额度 ≠ 超支 0 元）。设了额度时，已花严格大于额度才算超支。
     */
    val isOverBudget: Boolean get() = budgetAmount != null && spentAmount > budgetAmount
}
