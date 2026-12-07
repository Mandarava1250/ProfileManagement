package com.example.personalassistant.feature.finance.domain.model

/**
 * 预算「已用」的**统一计算**（Phase 32 B2）
 *
 * ## 为什么要抽出来
 *
 * 「已花 / 额度」这套推导在 App 里有四份：
 * - [MonthlyReport.usedRatio]（当月总额度）
 * - [AccountSummary.usedRatio]（多账户合计额度）
 * - [CategoryBudgetProgress.ratio]（单个分类的额度）
 * - `presentation/components/BudgetProgress.ratio`（UI 层的 Double 版）
 *
 * 四份各写一遍「除零怎么办、没设额度返回什么、超支怎么判」，早晚会有一份跑偏。
 * 现在收敛到这个类型里，**口径只有一处**。
 *
 * ## 两条关键规则
 *
 * - **没设额度 → [ratio] 是 null**，不是 0。
 *   没有额度就没有「比例」这回事；返回 0 会让上层误以为「设了 0 元额度且没花钱」。
 * - **额度 ≤ 0 → 0.0**（除零保护）。
 *
 * ## 单位
 *
 * 金额单位是**分**（Long）。UI 层那个 `BudgetProgress` 用的是**元**（Double），
 * 那是展示层的另一套口径，别混着传。
 */
data class BudgetUsage(
    /** 预算额度；**null = 没设预算** */
    val budgetAmount: Long?,
    /** 已用金额（单位：分） */
    val spentAmount: Long,
) {
    /** 已用比例（可 > 1，表示超支）；没设额度 → null；额度 ≤ 0 → 0.0 */
    val ratio: Double?
        get() {
            val budget = budgetAmount ?: return null
            if (budget <= 0L) return 0.0
            return spentAmount.toDouble() / budget.toDouble()
        }

    /** 进度条填充比例（钳制到 0..1，条形本身不会溢出）；没设额度 → 0 */
    val clampedRatio: Float get() = (ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat()

    /** 百分比文案（超支时可能 > 100%）；没设额度 → null */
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
