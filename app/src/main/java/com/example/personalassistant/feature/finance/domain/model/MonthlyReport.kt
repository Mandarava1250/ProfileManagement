package com.example.personalassistant.feature.finance.domain.model

/**
 * Phase 7a：月度报表（一次性快照，UI 渲染用）
 *
 * - [budget] 当月预算（可能为 null：用户未设置）
 * - [totalExpense] / [totalIncome] 当月累计支出/收入
 * - [expenseByCategory] 支出按分类汇总 [(categoryId, totalAmount)]，按金额降序
 * - [monthExpenseTrend] 按日支出趋势 [(dayBucketEpochDay, totalAmount)]，按日期升序
 *
 * 提供 [balance] / [usedRatio] 便捷字段给 UI 显示整体节奏。
 */
data class MonthlyReport(
    val yearMonth: String,
    val budget: MonthlyBudget?,
    val totalExpense: Long,
    val totalIncome: Long,
    val expenseByCategory: List<CategoryExpenseSum>,
    val monthExpenseTrend: List<DayExpenseSum>,
    // Phase 30 P5：同比 / 环比对比（null = 对比数据还没算出来，不显示这一块）
    val comparison: ExpenseComparison? = null,
    // Phase 30 P5：Top 分类近几期的走势（空 = 不足一个完整周期，不显示）
    val categoryTrends: List<CategoryTrend> = emptyList(),
) {
    /** 当月结余 = 收入 - 支出 */
    val balance: Long get() = totalIncome - totalExpense

    /** 已用预算比例（0..1+）；预算为 null 或 0 时返回 0 */
    val usedRatio: Double
        get() {
            val total = budget?.totalAmount ?: return 0.0
            if (total <= 0L) return 0.0
            return totalExpense.toDouble() / total.toDouble()
        }
}

/**
 * Phase 30 P5：支出的同比 / 环比
 *
 * ## 两个口径分别回答什么
 *
 * - **环比**（[previousLabel]）：和**上一个账期**比 —— 「这个月比上个月多花了多少」。
 *   账单波动的主因是季节性的（换季买衣服、年底有奖金），环比能立刻反映这种节奏。
 * - **同比**（[yearOverYearLabel]）：和**去年同一个账期**比 —— 「今年比去年多花了多少」。
 *   它能滤掉季节性：去年 12 月买羽绒服、这个月也买，环比会告警，同比不会。
 *
 * 两个都看，才知道「变贵了」还是「今年花得比去年多」。
 *
 * ## 变化率为什么可能为 null
 *
 * 对比基数为 0 时算不出变化率（除以 0）—— 比如去年这个账期压根没花钱。
 * 这时**不编一个数**，返回 null 让 UI 显示「—」。
 * 强行显示「+∞%」或者「0%」都是在骗人。
 */
data class ExpenseComparison(
    /** 当前账期支出 */
    val currentExpense: Long,
    /** 上一个账期标签（如 "2026-10"）与其支出 */
    val previousLabel: String,
    val previousExpense: Long,
    /** 去年同一账期标签（如 "2025-11"）与其支出 */
    val yearOverYearLabel: String,
    val yearOverYearExpense: Long,
) {
    /** 环比变化率（正 = 花多了）；基数为 0 时 null */
    val previousChangeRate: Double?
        get() = if (previousExpense <= 0L) {
            null
        } else {
            (currentExpense - previousExpense).toDouble() / previousExpense.toDouble()
        }

    /** 同比变化率（正 = 花多了）；基数为 0 时 null */
    val yearOverYearChangeRate: Double?
        get() = if (yearOverYearExpense <= 0L) {
            null
        } else {
            (currentExpense - yearOverYearExpense).toDouble() / yearOverYearExpense.toDouble()
        }
}

/**
 * Phase 30 P5：单个分类近几期的支出走势
 *
 * [periodLabels] 与 [amounts] 一一对应，按时间**从旧到新**排列。
 */
data class CategoryTrend(
    val categoryId: Long,
    /** 期间标签（如 ["2026-08", "2026-09", "2026-10"]），从旧到新 */
    val periodLabels: List<String>,
    /** 各期间的支出金额，与 [periodLabels] 一一对应 */
    val amounts: List<Long>,
)

/**
 * Phase 30 P5：报表的附加洞察（同比 / 环比 + 分类趋势）
 *
 * 单独成 model 而不是直接塞进 [MonthlyReport]，是为了让
 * 「基础报表」与「对比洞察」能**分别加载** —— 对比要多查三段历史，慢一点；
 * 基础数字先出来、对比后补上，用户不用干等一整张报表。
 */
data class MonthlyReportInsight(
    val comparison: ExpenseComparison,
    val categoryTrends: List<CategoryTrend>,
)

/** 分类支出汇总 */
data class CategoryExpenseSum(
    val categoryId: Long,
    val total: Long,
)

/** 按日支出汇总 */
data class DayExpenseSum(
    /** 当天 EpochDay（LocalDate.toEpochDay()） */
    val dayBucket: Long,
    val total: Long,
)
