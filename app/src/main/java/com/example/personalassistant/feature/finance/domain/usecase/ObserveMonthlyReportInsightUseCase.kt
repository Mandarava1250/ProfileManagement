package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.data.local.CategoryExpenseRow
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.CategoryExpensePoint
import com.example.personalassistant.feature.finance.domain.model.ExpenseComparison
import com.example.personalassistant.feature.finance.domain.model.MonthlyReportInsight
import com.example.personalassistant.feature.finance.domain.util.CategoryTrendCalculator
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.settings.FinanceCutoffSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.YearMonth
import javax.inject.Inject

/**
 * Phase 30 P5：月度报表的**同比 / 环比 + 分类趋势**
 *
 * ## 它补的是报表缺的「时间维度」
 *
 * 原报表只回答「这个月花了多少」—— 是个**快照**。
 * 但用户真正想知道的是「比上个月多花了多少」「是不是今年一直花得多」。
 * 所以这里额外算两件事：
 *
 * 1. **环比**：当前账期 vs 上一个账期
 * 2. **同比**：当前账期 vs 去年同一个账期
 *
 * 两个都看，才知道「变贵了」还是「今年整体比去年多」。
 *
 * ## 为什么单独一个 UseCase，而不是塞进 [GetMonthlyReportUseCase]
 *
 * `combine` 的变参版本**最多 5 路**（再往上要用 `combine(listOf(...))`，
 * 那样类型会被擦成 `Any?`）。原报表已经占了 5 路（预算 / 支出 / 收入 / 分类 / 趋势），
 * 对比要再加 3 路（环比 / 同比 / 明细）。
 *
 * 所以这里把「对比 + 趋势」打包成一个 [MonthlyReportInsight]，
 * 报表那边只多加**一路**。
 *
 * ## 账期口径
 *
 * 全部区间都走 [BillingCycle.rangeOf]，和报表主体**同一套账期**。
 * 不用自然月：截止日不是 1 号时，自然月会让「预算的月」和「花钱的月」错位半个月。
 */
class ObserveMonthlyReportInsightUseCase @Inject constructor(
    private val financeDao: FinanceDao,
    private val currentAccountRepository: CurrentAccountRepository,
    private val settingsRepository: FinanceCutoffSettings,
) {
    /** 账期月截止日策略（1-31 号，默认 1 = 自然月） */
    private val cutoffPolicyFlow: Flow<MonthCutoffPolicy> = combine(
        settingsRepository.financeMonthCutoffDay,
        settingsRepository.financeMonthCutoffFallbackDay,
        settingsRepository.financeMonthCutoffEffectiveFrom,
    ) { day, fallbackDay, effectiveFrom ->
        MonthCutoffPolicy(cutoffDay = day, fallbackDay = fallbackDay, effectiveFromYm = effectiveFrom)
    }

    operator fun invoke(yearMonth: String): Flow<MonthlyReportInsight> =
        cutoffPolicyFlow.flatMapLatest { policy ->
            val current = YearMonth.parse(yearMonth)
            val previous = current.minusMonths(1)
            val yearOverYear = current.minusYears(1)

            val (currentStart, currentEnd) = BillingCycle.rangeOf(current.toString(), policy)
            val (previousStart, previousEnd) = BillingCycle.rangeOf(previous.toString(), policy)
            val (yoyStart, yoyEnd) = BillingCycle.rangeOf(yearOverYear.toString(), policy)

            // 趋势：近 TREND_PERIODS 个账期，**从旧到新**排列（最后一期就是当前账期）
            val trendPeriods = (CategoryTrendCalculator.TREND_PERIODS - 1 downTo 0)
                .map { current.minusMonths(it.toLong()) }
            val trendRanges = trendPeriods.map { ym ->
                val (start, endExclusive) = BillingCycle.rangeOf(ym.toString(), policy)
                CategoryTrendCalculator.Period.of(ym, start, endExclusive)
            }
            val trendStart = trendRanges.first().range.first
            val trendEnd = trendRanges.last().range.last + 1

            currentAccountRepository.currentAccountIdFlow().flatMapLatest { accountId ->
                combine(
                    financeDao.observeMonthlyExpense(accountId, currentStart, currentEnd),
                    financeDao.observeMonthlyExpense(accountId, previousStart, previousEnd),
                    financeDao.observeMonthlyExpense(accountId, yoyStart, yoyEnd),
                    financeDao.observeExpenseRows(accountId, trendStart, trendEnd),
                ) { currentExpense, previousExpense, yoyExpense, rows ->
                    MonthlyReportInsight(
                        comparison = ExpenseComparison(
                            currentExpense = currentExpense ?: 0L,
                            previousLabel = previous.toString(),
                            previousExpense = previousExpense ?: 0L,
                            yearOverYearLabel = yearOverYear.toString(),
                            yearOverYearExpense = yoyExpense ?: 0L,
                        ),
                        categoryTrends = CategoryTrendCalculator.calculate(
                            points = rows.map {
                                CategoryExpensePoint(
                                    categoryId = it.categoryId,
                                    date = it.date,
                                    amount = it.amount,
                                )
                            },
                            periods = trendRanges,
                        ),
                    )
                }
            }
        }

    /**
     * 趋势计算本身在 [CategoryTrendCalculator]（纯函数，可直接单测）。
     *
     * 这里只负责把 Room 的 POJO 映射成领域模型，再把账期区间交给它。
     */
}
