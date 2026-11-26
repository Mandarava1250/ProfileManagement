package com.example.personalassistant.feature.finance.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5：跨账户汇总模型的折叠与派生规则。
 *
 * 全部是纯函数，因此能在 JVM 上严格断言 —— 而这些规则恰好是「数字看着对、
 * 结论却是错的」最容易发生的地方：合计少加一个账户、转账被当成支出、
 * 半对转账被平均成一个看起来正常的数。
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * 领域模型已全面 Long 化，金额一律是**分**（[AccountBudgetSummary] / [AccountBalance] /
 * [GlobalMonthlySums] 都是 Long）。所以本文件的构造入参与断言**全部写分**：
 * 1000.0 元 → 100000L，25.5 元 → 2550L。
 *
 * 只有比值类字段（[BudgetSummaryTotals.usedRatio]）仍是 Double —— 它本来就是比例，
 * 与单位无关（分 ÷ 分 = 无量纲），不需要换算。
 */
class AccountSummaryTest {

    private fun row(
        id: Long = 1L,
        budget: Long?,
        expense: Long = 0L,
        transferIn: Long = 0L,
        transferOut: Long = 0L,
        initial: Long = 0L,
    ) = AccountBudgetSummary(
        accountId = id,
        accountName = "账户$id",
        budgetAmount = budget,
        expense = expense,
        transferIn = transferIn,
        transferOut = transferOut,
        initialBalance = initial,
    )

    // ===== 未设预算 ≠ 预算为 0 =====

    @Test
    fun `未设预算的行不计入合计但仍占一个账户位并被单独计数`() {
        val totals = BudgetSummaryTotals.from(
            listOf(
                row(id = 1L, budget = 100000L, expense = 30000L),
                row(id = 2L, budget = null, expense = 5000L),
            ),
        )

        // 预算侧：只有设了预算的那个账户进分母
        assertEquals(100000L, totals.totalBudget)
        // 支出侧：两个账户都进（钱是真花掉的）
        assertEquals(35000L, totals.totalExpense)
        assertEquals(2, totals.accountCount)
        // 关键：缺口必须暴露出来，否则用户不知道 totalBudget 少算了一个账户
        assertEquals(1, totals.accountsMissingBudget)
    }

    @Test
    fun `预算设成 0 与未设预算是两件事`() {
        val zero = row(budget = 0L)
        val missing = row(budget = null)

        assertFalse("预算 0 是明确设定，不算缺失", zero.budgetMissing)
        assertTrue("null 才是未设", missing.budgetMissing)
        // 预算 0 且支出 0：不超支
        assertFalse(zero.isOverBudget)
        // 未设预算：谈不上超支，绝不能报成「超支」
        assertFalse(missing.isOverBudget)
        assertNull("未设预算时剩余是 null，不能当 0 用", missing.remaining)
    }

    @Test
    fun `全部账户都未设预算时合计为 0 且不除零`() {
        val totals = BudgetSummaryTotals.from(
            listOf(row(id = 1L, budget = null, expense = 8000L), row(id = 2L, budget = null)),
        )
        assertEquals(0L, totals.totalBudget)
        // usedRatio 分母为 0 —— 模型里必须返回 0 而不是 NaN/异常
        assertEquals(0.0, totals.usedRatio, 0.0001)
        assertEquals(2, totals.accountsMissingBudget)
    }

    @Test
    fun `超支判定严格大于`() {
        assertFalse("等于预算不算超", row(budget = 10000L, expense = 10000L).isOverBudget)
        // 100.01 元 = 10001 分 —— 差 1 分就算超支
        assertTrue(row(budget = 10000L, expense = 10001L).isOverBudget)
        assertEquals(0L, row(budget = 10000L, expense = 10000L).remaining ?: -1L)
    }

    // ===== 转账不污染支出 =====

    @Test
    fun `转账进出单独成项 不并进支出与预算剩余`() {
        val r = row(id = 1L, budget = 100000L, expense = 20000L, transferIn = 50000L, transferOut = 10000L)
        // 剩余只看 expense；转账改了余额但不该动预算剩余
        assertEquals(80000L, r.remaining ?: -1L)
        assertEquals(50000L, r.transferIn)
        assertEquals(10000L, r.transferOut)

        val totals = BudgetSummaryTotals.from(listOf(r))
        // 合计的 totalExpense 不受转账影响
        assertEquals(20000L, totals.totalExpense)
        // 转账总额取转入侧
        assertEquals(50000L, totals.totalTransfer)
    }

    // ===== 半对转账是可检测的数据异常 =====

    @Test
    fun `转入转出对不上时报不平衡 而不是偷偷取平均`() {
        val balanced = BudgetSummaryTotals.from(
            listOf(row(id = 1L, budget = 10000L, transferOut = 30000L), row(id = 2L, budget = 10000L, transferIn = 30000L)),
        )
        assertFalse("正常成对转账两边相等", balanced.transferImbalanced)
        assertEquals(30000L, balanced.totalTransfer)

        // 模拟「只导入了一半」：A 有转出、B 没有对应转入
        val broken = BudgetSummaryTotals.from(
            listOf(row(id = 1L, budget = 10000L, transferOut = 30000L), row(id = 2L, budget = 10000L)),
        )
        assertTrue("半对转账必须被标成异常", broken.transferImbalanced)
        // 且不能因为不平衡就把 totalTransfer 变成中间值 —— 它仍如实取转入侧（0）
        assertEquals(0L, broken.totalTransfer)
    }

    @Test
    fun `一分以内的浮点误差不算不平衡`() {
        // Phase 31 3.3：金额改成整数「分」之后，**二进制浮点误差不复存在** ——
        // 「0.1 + 0.2」那种坑只在 Double 上出现。分已经是最小单位，
        // 所以容差 [BudgetSummaryTotals.TRANSFER_BALANCE_TOLERANCE] 只能是 0：
        // 两边分毫不差（都是 30 分）才算平衡；差 1 分就是真的对不上，
        // 那属于「半对转账」，由上一个用例覆盖。
        val totals = BudgetSummaryTotals.from(
            listOf(
                row(id = 1L, budget = 10000L, transferOut = 30L),
                row(id = 2L, budget = 10000L, transferIn = 30L),
            ),
        )
        assertFalse("分毫不差时不算不平衡", totals.transferImbalanced)
        assertEquals(30L, totals.totalTransfer)
    }

    // ===== 派生余额要能自证 =====

    @Test
    fun `余额等于期初加收入减支出加净转入`() {
        val balance = AccountBalance(
            accountId = 1L,
            accountName = "A",
            initialBalance = 50000L,
            income = 20000L,
            expense = 38000L,
            transferNet = -5000L,
        )
        assertEquals(27000L, balance.balance)
    }

    @Test
    fun `净转入为零时余额不受转账影响`() {
        val balance = AccountBalance(1L, "A", initialBalance = 10000L, income = 0L, expense = 0L, transferNet = 0L)
        assertEquals(10000L, balance.balance)
    }

    // ===== 流水侧全局合计 =====

    @Test
    fun `全局结余只由收支决定 转账不改结余`() {
        val sums = GlobalMonthlySums(expense = 40000L, income = 100000L, transferOut = 30000L, transferIn = 30000L)
        assertEquals(60000L, sums.balance)
        assertFalse(sums.transferImbalanced)
    }

    @Test
    fun `空表时全局合计四项均为零而非空`() {
        val empty = GlobalMonthlySums(0L, 0L, 0L, 0L)
        assertEquals(0L, empty.balance)
        assertFalse(empty.transferImbalanced)
    }
}
