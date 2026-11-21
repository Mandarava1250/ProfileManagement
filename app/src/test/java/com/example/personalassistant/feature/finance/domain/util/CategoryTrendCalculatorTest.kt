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
 */
class CategoryTrendCalculatorTest {

    /** 三个账期，每个 1_000_000 毫秒宽 */
    private val periods = listOf(
        CategoryTrendCalculator.Period("2026-08", 0L until 1_000_000L),
        CategoryTrendCalculator.Period("2026-09", 1_000_000L until 2_000_000L),
        CategoryTrendCalculator.Period("2026-10", 2_000_000L until 3_000_000L),
    )

    private fun point(categoryId: Long, date: Long, amount: Double) =
        CategoryExpensePoint(categoryId = categoryId, date = date, amount = amount)

    @Test
    fun `no points yields empty list`() {
        assertTrue(CategoryTrendCalculator.calculate(emptyList(), periods).isEmpty())
    }

    @Test
    fun `no periods yields empty list`() {
        val points = listOf(point(1L, 0L, 10.0))
        assertTrue(CategoryTrendCalculator.calculate(points, emptyList()).isEmpty())
    }

    @Test
    fun `categories are ranked by current period amount`() {
        val points = listOf(
            // 分类 1 在当前账期花 100
            point(1L, 2_100_000L, 100.0),
            // 分类 2 在当前账期花 300 —— 应当排第一
            point(2L, 2_100_000L, 300.0),
            // 分类 3 在当前账期花 200
            point(3L, 2_100_000L, 200.0),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods)
        assertEquals(listOf(2L, 3L, 1L), trends.map { it.categoryId })
    }

    @Test
    fun `top categories are limited by the parameter`() {
        val points = listOf(
            point(1L, 2_100_000L, 100.0),
            point(2L, 2_100_000L, 300.0),
            point(3L, 2_100_000L, 200.0),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods, topCategories = 2)
        assertEquals(listOf(2L, 3L), trends.map { it.categoryId })
    }

    @Test
    fun `period without spending is recorded as zero instead of a missing point`() {
        val points = listOf(
            // 分类 1 只有当前账期有流水
            point(1L, 2_100_000L, 100.0),
        )
        val trend = CategoryTrendCalculator.calculate(points, periods).single()
        assertEquals(listOf("2026-08", "2026-09", "2026-10"), trend.periodLabels)
        // 早期两期记 0（不是缺位）—— 少一个点趋势线会连错
        assertEquals(listOf(0.0, 0.0, 100.0), trend.amounts)
    }

    @Test
    fun `multiple rows in the same period are summed`() {
        val points = listOf(
            point(1L, 2_100_000L, 100.0),
            point(1L, 2_200_000L, 50.0),
        )
        val trend = CategoryTrendCalculator.calculate(points, periods).single()
        assertEquals(150.0, trend.amounts.last(), 0.0)
    }

    @Test
    fun `rows outside every period are ignored`() {
        val points = listOf(
            point(1L, 2_100_000L, 100.0),
            // 落在所有账期之外
            point(9L, 99_000_000L, 777.0),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods)
        assertEquals(1, trends.size)
        assertEquals(1L, trends.single().categoryId)
    }

    @Test
    fun `labels follow the period order given by the caller`() {
        val points = listOf(
            // 放在**当前账期**（最后一期）—— Top 分类是按当前账期金额挑的
            point(1L, 2_100_000L, 10.0),
        )
        val trends = CategoryTrendCalculator.calculate(points, periods)
        assertEquals(
            listOf("2026-08", "2026-09", "2026-10"),
            trends.single().periodLabels,
        )
        // 金额按期间顺序排列：从旧到新，前两期 0、当前期 10
        assertEquals(listOf(0.0, 0.0, 10.0), trends.single().amounts)
    }
}
