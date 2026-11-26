package com.example.personalassistant.feature.finance.domain.util

import com.example.personalassistant.feature.finance.domain.model.CategoryExpensePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 30 P5：分类趋势的纯计算测试
 *
 * 覆盖：
 * - 没有明细 / 没有账期 → 空列表
 * - 按**当前账期**金额排序取 Top N（不是按历史总额）
 * - 早期账期没有流水的分类 → 记 0 而不是缺位（少一个点趋势线会连错）
 * - 同一分类同一账期的多笔流水累加
 * - 落在所有账期之外的明细被忽略
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * [CategoryExpensePoint.amount] 与 [CategoryTrend.amounts] 都是**分**（Long），
 * 所以这里写分：100.0 元 → 10000L。
 */
class CategoryTrendCalculatorTest {

    /** 三个账期，每个 1_000_000 毫秒宽 */
    private val periods = listOf(
        CategoryTrendCalculator.Period("2026-08", 0L until 1_000_000L),
        CategoryTrendCalculator.Period("2026-09", 1_000_000L until 2_000_000L),
        CategoryTrendCalculator.Period("2026-10", 2_000_000L until 3_000_000L),
    )

    private fun point(categoryId: Long, date: Long, amount: Long) =
        CategoryExpensePoint(categoryId = categoryId, date = date, amount = amount)

    @Test
    fun `no points yields empty list`() {
        assertTrue(CategoryTrendCalculator.calculate(emptyList(), periods).isEmpty())
    }

    @Test
    fun `no periods yields empty list`() {
        val points = listOf(point(1L, 0L, 1000L))
        assertTrue(CategoryTrendCalculator.calculate(points, emptyList()).isEmpty())
    }

    @Test
    fun `categories are ranked by current period amount`() {
        val points = listOf(
            // 分类 1 在当前账期花 100
            point(1L, 2_100_000L, 10000L),
            // 分类 2 在当前账期花 300 —— 应当排第一
            point(2L, 2_100_000L, 30000L),
            // 分类 3 在当前账期花 200
            point(3L, 2_100_000L, 20000L),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods)
        assertEquals(listOf(2L, 3L, 1L), trends.map { it.categoryId })
    }

    @Test
    fun `top categories are limited by the parameter`() {
        val points = listOf(
            point(1L, 2_100_000L, 10000L),
            point(2L, 2_100_000L, 30000L),
            point(3L, 2_100_000L, 20000L),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods, topCategories = 2)
        assertEquals(listOf(2L, 3L), trends.map { it.categoryId })
    }

    @Test
    fun `period without spending is recorded as zero instead of a missing point`() {
        val points = listOf(
            // 分类 1 只有当前账期有流水
            point(1L, 2_100_000L, 10000L),
        )
        val trend = CategoryTrendCalculator.calculate(points, periods).single()
        assertEquals(listOf("2026-08", "2026-09", "2026-10"), trend.periodLabels)
        // 早期两期记 0（不是缺位）—— 少一个点趋势线会连错
        assertEquals(listOf(0L, 0L, 10000L), trend.amounts)
    }

    @Test
    fun `multiple rows in the same period are summed`() {
        val points = listOf(
            point(1L, 2_100_000L, 10000L),
            point(1L, 2_200_000L, 5000L),
        )
        val trend = CategoryTrendCalculator.calculate(points, periods).single()
        assertEquals(15000L, trend.amounts.last())
    }

    @Test
    fun `rows outside every period are ignored`() {
        val points = listOf(
            point(1L, 2_100_000L, 10000L),
            // 落在所有账期之外
            point(9L, 99_000_000L, 77700L),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods)
        assertEquals(1, trends.size)
        assertEquals(1L, trends.single().categoryId)
    }

    @Test
    fun `labels follow the period order given by the caller`() {
        val points = listOf(
            // 放在**当前账期**（最后一期）—— Top 分类是按当前账期金额挑的
            point(1L, 2_100_000L, 1000L),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods)
        assertEquals(
            listOf("2026-08", "2026-09", "2026-10"),
            trends.single().periodLabels,
        )
        // 金额按期间顺序排列：从旧到新，前两期 0、当前期 10
        assertEquals(listOf(0L, 0L, 1000L), trends.single().amounts)
    }
}
