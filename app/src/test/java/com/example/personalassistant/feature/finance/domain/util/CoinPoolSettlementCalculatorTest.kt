package com.example.personalassistant.feature.finance.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 批次 D：零钱池「当日净结余」纯计算的 JVM 单测
 *
 * 口径（伙伴已拍板）：
 * ```
 * settleAmount(D) = daily_pools[D].dailyBudget
 *                 + daily_pools[D].totalIncomeToday
 *                 - daily_pools[D].totalSpentToday
 * ```
 *
 * 纯函数 → 不需要 Robolectric，也不需要数据库，毫秒级验证。
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * [CoinPoolSettlementCalculator.settleAmount] 的入参与返回值都是**分**（Long），
 * 所以这里写分：100.0 元 → 10000L，30.0 元 → 3000L。
 */
class CoinPoolSettlementCalculatorTest {

    @Test
    fun `surplus when spent less than budget`() {
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 10000L,
            totalIncomeToday = 0L,
            totalSpentToday = 3000L,
        )
        assertEquals(7000L, amount)
    }

    @Test
    fun `negative when spent more than budget`() {
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 10000L,
            totalIncomeToday = 0L,
            totalSpentToday = 15000L,
        )
        assertEquals(-5000L, amount)
    }

    @Test
    fun `zero when spent exactly budget`() {
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 10000L,
            totalIncomeToday = 0L,
            totalSpentToday = 10000L,
        )
        assertEquals(0L, amount)
    }

    @Test
    fun `income increases the settlement amount`() {
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 10000L,
            totalIncomeToday = 5000L,
            totalSpentToday = 2000L,
        )
        assertEquals(13000L, amount)
    }

    @Test
    fun `income can offset overspend`() {
        // 额度 100，花了 120，但当天又赚了 50 → 净结余 +30（不钳到 0）
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 10000L,
            totalIncomeToday = 5000L,
            totalSpentToday = 12000L,
        )
        assertEquals(3000L, amount)
    }

    @Test
    fun `all zeros yields zero`() {
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 0L,
            totalIncomeToday = 0L,
            totalSpentToday = 0L,
        )
        assertEquals(0L, amount)
    }

    @Test
    fun `no budget but spent money yields negative`() {
        // 兜底建的 daily_pools 行（额度 0）也可能是负的 —— 那天花了钱
        val amount = CoinPoolSettlementCalculator.settleAmount(
            dailyBudget = 0L,
            totalIncomeToday = 0L,
            totalSpentToday = 4200L,
        )
        assertEquals(-4200L, amount)
    }

    @Test
    fun `settling twice does not change the per-day amount`() {
        // 结算额是「当天那一行」的纯函数 —— 算两次结果一样，
        // 幂等由「同一天不重复累加」保证，而不是靠这个函数。
        val first = CoinPoolSettlementCalculator.settleAmount(10000L, 0L, 3000L)
        val second = CoinPoolSettlementCalculator.settleAmount(10000L, 0L, 3000L)
        assertEquals(first, second)
    }

    @Test
    fun `live balance sums past days and updates when historical spending changes`() {
        val rows = listOf(
            CoinPoolDayRow(dailyBudget = 10000L, totalIncomeToday = 0L, totalSpentToday = 3000L),
            CoinPoolDayRow(dailyBudget = 10000L, totalIncomeToday = 2000L, totalSpentToday = 5000L),
        )
        assertEquals(14000L, CoinPoolSettlementCalculator.liveBalance(rows))

        // 补记或删除过去某天的流水，只改变那天的 totalSpentToday → 余额立即重算
        val afterAddingExpense = rows.mapIndexed { index, row ->
            if (index == 0) row.copy(totalSpentToday = row.totalSpentToday + 4000L) else row
        }
        assertEquals(10000L, CoinPoolSettlementCalculator.liveBalance(afterAddingExpense))
        val afterDeletingExpense = afterAddingExpense.mapIndexed { index, row ->
            if (index == 0) row.copy(totalSpentToday = row.totalSpentToday - 4000L) else row
        }
        assertEquals(14000L, CoinPoolSettlementCalculator.liveBalance(afterDeletingExpense))
    }

    @Test
    fun `live balance is zero at new cycle start`() {
        // 新账期刚开始时「今天之前」没有属于本账期的行 → 自动归零
        assertEquals(0L, CoinPoolSettlementCalculator.liveBalance(emptyList()))
    }
}
