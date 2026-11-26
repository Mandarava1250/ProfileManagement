package com.example.personalassistant.feature.finance.domain.util

import com.example.personalassistant.feature.finance.domain.model.CategoryExpensePoint
import com.example.personalassistant.feature.finance.domain.model.CategoryTrend
import java.time.YearMonth

/**
 * Phase 30 P5：分类趋势的**纯计算**
 *
 * ## 为什么要抽成纯函数
 *
 * 趋势算法本身没什么 IO —— 就是把一堆明细行按账期归类再排序。
 * 但它藏在一个 Room 驱动的 UseCase 里的话，单测就得把整个 DAO 搭起来。
 *
 * 抽出来之后：
 * - 纯 JVM 单测直接覆盖（无 Room / 无设备 / 无 Android）
 * - 账期切分的口径由**调用方**（UseCase）用 [com.example.personalassistant.feature.finance.domain.BillingCycle] 算好再传进来，
 *   所以这个函数不需要知道「月截止日」是什么
 *
 * 这与仓库既有约定一致（`HabitStatsCalculator` 同样是「无 IO、无 Android 依赖」的纯函数）。
 */
object CategoryTrendCalculator {

    /** 趋势展示几个账期（含当前） */
    const val TREND_PERIODS = 4

    /** 趋势展示几个分类 */
    const val TREND_TOP_CATEGORIES = 3

    /**
     * 算出 Top 分类的近几期走势
     *
     * @param points 区间内的分类支出明细
     * @param periods 账期列表，**从旧到新**排列，每项是 (账期标签, 该账期的闭区间)
     * @param topCategories 取当前账期花得最多的几个分类
     * @return 每个分类一条 [CategoryTrend]；没有数据时返回空列表
     */
    fun calculate(
        points: List<CategoryExpensePoint>,
        periods: List<Period>,
        topCategories: Int = TREND_TOP_CATEGORIES,
    ): List<CategoryTrend> {
        if (points.isEmpty() || periods.isEmpty()) return emptyList()

        val lastIndex = periods.lastIndex
        // (categoryId, periodIndex) → 该分类在该账期的支出合计
        // ⚠️ 值类型是 **Long（分）** —— `CategoryTrend.amounts` 现在是 `List<Long>`，
        // 而 `CategoryExpensePoint.amount` 已经是整数分。这里若留 Double，
        // 就会在累加时把「分」当浮点加，白白引入浮点误差。
        val totals = HashMap<Pair<Long, Int>, Long>()
        for (point in points) {
            val index = periods.indexOfFirst { point.date in it.range }
            if (index < 0) continue
            val key = point.categoryId to index
            totals[key] = (totals[key] ?: 0L) + point.amount
        }

        // 只取**当前账期**花得最多的几个分类 —— 那是用户此刻最在意的
        val topIds = totals.entries
            .filter { it.key.second == lastIndex }
            .sortedByDescending { it.value }
            .take(topCategories)
            .map { it.key.first }
        if (topIds.isEmpty()) return emptyList()

        val labels = periods.map { it.label }
        return topIds.map { categoryId ->
            CategoryTrend(
                categoryId = categoryId,
                periodLabels = labels,
                // 某个分类在早期账期没流水 → 记 0（不是 null）：
                // 「没花钱」和「数据缺失」在简笔图里长得一样，
                // 但**保留位置**很重要 —— 少一个点，趋势线会连错。
                amounts = periods.indices.map { totals[categoryId to it] ?: 0L },
            )
        }
    }

    /**
     * 一个账期
     *
     * @param label 账期标签（yyyy-MM）
     * @param range 该账期的**闭区间**（[start, end]）
     */
    data class Period(
        val label: String,
        val range: LongRange,
    ) {
        companion object {
            /** 由 YearMonth + 左闭右开的毫秒区间构造 */
            fun of(ym: YearMonth, start: Long, endExclusive: Long): Period =
                Period(ym.toString(), start until endExclusive)
        }
    }
}
