package com.example.personalassistant.feature.finance.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BudgetUsage] 的口径测试（Phase 32 B2）
 *
 * 这套推导以前散在四个地方各写一遍，最容易出的错是「没设额度」被当成 0 ——
 * 那会让上层以为「设了 0 元额度且没花钱」。
 */
class BudgetUsageTest {

    @Test
    fun `no budget means no ratio`() {
        val usage = BudgetUsage(budgetAmount = null, spentAmount = 30_000L)
        assertNull(usage.ratio)
        assertNull(usage.percentText)
        assertNull(usage.remaining)
        assertFalse(usage.isOverBudget)
        assertEquals(0f, usage.clampedRatio, 0.0001f)
    }

    @Test
    fun `zero budget does not divide by zero`() {
        val usage = BudgetUsage(budgetAmount = 0L, spentAmount = 30_000L)
        assertEquals(0.0, usage.ratio!!, 0.0001)
        // 额度为 0 且有支出 → 判定超支。这跟既有行为一致（CategoryBudgetProgress 一直这么判）。
        // 实际库里不会有「额度 0」的分类行（SetCategoryBudgetUseCase 把 0 解释成「清除」），所以这只是边界兜底。
        assertTrue(usage.isOverBudget)
    }

    @Test
    fun `negative budget does not divide by zero`() {
        val usage = BudgetUsage(budgetAmount = -1L, spentAmount = 30_000L)
        assertEquals(0.0, usage.ratio!!, 0.0001)
    }

    @Test
    fun `ratio is spent over budget`() {
        val usage = BudgetUsage(budgetAmount = 100_000L, spentAmount = 25_000L)
        assertEquals(0.25, usage.ratio!!, 0.0001)
        assertEquals("25%", usage.percentText)
        assertEquals(75_000L, usage.remaining)
        assertFalse(usage.isOverBudget)
    }

    @Test
    fun `over budget clamps the bar but keeps the ratio`() {
        val usage = BudgetUsage(budgetAmount = 100_000L, spentAmount = 150_000L)
        assertEquals(1.5, usage.ratio!!, 0.0001)
        assertEquals(1f, usage.clampedRatio, 0.0001f)
        assertEquals("150%", usage.percentText)
        assertEquals(-50_000L, usage.remaining)
        assertTrue(usage.isOverBudget)
    }

    @Test
    fun `exactly at budget is not over budget`() {
        val usage = BudgetUsage(budgetAmount = 100_000L, spentAmount = 100_000L)
        assertEquals(1.0, usage.ratio!!, 0.0001)
        assertEquals(0L, usage.remaining)
        assertFalse(usage.isOverBudget)
    }
}
