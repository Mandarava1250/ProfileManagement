package com.example.personalassistant.feature.calendar.presentation

import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.feature.finance.domain.model.DailyPool
import com.example.personalassistant.feature.finance.domain.model.MonthlyBudget

/**
 * 今日概览 —— 日历「日」视图顶部那条横条的数据
 *
 * 放在 presentation 层而不是 domain 层：它是**为日历页服务的视图模型**，
 * 不是日历这个领域自己的概念。domain 层不因此依赖 finance 模块。
 *
 * ## ⚠️ 单位：这里刻意**混用两种单位**，且各自都有理由
 *
 * - [monthBudget] 是领域模型 [MonthlyBudget] —— `totalAmount` 是**分**（Long）
 * - [monthSpent] 是 UI 状态（由 [com.example.personalassistant.feature.calendar.presentation.CalendarViewModel]
 *   从领域层的「分」换算而来）—— **元**（Double）
 *
 * 所以**不能**直接 `totalAmount - spent` 也不**能**直接 `spent / totalAmount`：
 * 一个是 3000 分，一个是 1234.5 元，相减/相除出来的数字没有任何意义
 * （差 100 倍），而且 Kotlin **不会**报错 —— 这是一个纯静默的语义 bug。
 *
 * 修法：**运算统一到「分」，展示再转回「元」**。
 * 下面的两个派生属性对外仍是 `Double?`（元），
 * 消费方 [com.example.personalassistant.feature.calendar.presentation.components.DayCalendarView] 不用改。
 *
 * @param monthBudget 本月预算（null = 用户没设预算）
 * @param dailyPool 今日零钱池（null = 今天还没生成）
 * @param monthSpent 本月已花（null = 拿不到账期口径的支出）
 */
data class TodayOverview(
    val monthBudget: MonthlyBudget? = null,
    val dailyPool: DailyPool? = null,
    val monthSpent: Double? = null,
) {
    /**
     * 本月预算还剩多少（**元**）
     *
     * 任一数据缺失 → null。横条据此隐藏这一段，
     * 而不是显示「剩余 0」这种会误导人的假信息。
     */
    val budgetRemaining: Double?
        get() {
            val budget = monthBudget ?: return null
            val spent = monthSpent ?: return null
            // 先把「元」的已花换成分，再和「分」的预算相减 → 结果是分
            return centsToYuan(budget.totalAmount - yuanToCents(spent))
        }

    /** 已用比例（0..1+），null = 无法计算 */
    val usedRatio: Double?
        get() {
            val budget = monthBudget ?: return null
            val spent = monthSpent ?: return null
            if (budget.totalAmount <= 0L) return null
            // 同样是「先统一到分再相除」：分子分母同单位，比例才是对的
            return yuanToCents(spent).toDouble() / budget.totalAmount.toDouble()
        }

    /** 预算是否已经超支 */
    val isOverBudget: Boolean
        get() = usedRatio != null && usedRatio!! > 1.0
}
