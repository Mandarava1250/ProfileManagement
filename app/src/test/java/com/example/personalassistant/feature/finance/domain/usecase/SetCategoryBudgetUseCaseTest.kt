package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Phase 30 P5：SetCategoryBudgetUseCase 单元测试
 *
 * 覆盖：
 * - 负数额度被拒绝
 * - 额度 = 0 → 清除该分类该月的预算（不是新增一条 0 元额度）
 * - 正常路径写入额度
 * - 同一分类同一月二次设置 → 覆盖（行数恒为 1，id 不变）
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * UseCase 入参与 [com.example.personalassistant.feature.finance.domain.model.CategoryBudget.amount]
 * 都是**分**（Long），所以这里写分：500.0 元 → 50000L。
 */
class SetCategoryBudgetUseCaseTest {

    private lateinit var repo: FakeFinanceRepository
    private lateinit var useCase: SetCategoryBudgetUseCase

    @Before
    fun setup() {
        repo = FakeFinanceRepository()
        useCase = SetCategoryBudgetUseCase(repo)
    }

    @Test
    fun `negative amount is rejected`() = runTest {
        try {
            // -1.0 元 = -100 分
            useCase(categoryId = 1L, yearMonth = "2026-09", amount = -100L)
            fail("Expected IllegalArgumentException for negative amount")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("负数"))
        }
    }

    @Test
    fun `positive amount is persisted`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 50000L)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(1, budgets.size)
        assertEquals(1L, budgets[0].categoryId)
        assertEquals(50000L, budgets[0].amount)
    }

    @Test
    fun `zero amount clears the budget instead of storing a zero row`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 50000L)
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 0L)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertTrue("额度清零后不该留下 0 元的那一行", budgets.isEmpty())
    }

    @Test
    fun `setting the same category and month again overwrites`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 50000L)
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 80000L)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(1, budgets.size)
        assertEquals(80000L, budgets[0].amount)
    }

    @Test
    fun `different categories keep separate budgets`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 50000L)
        useCase(categoryId = 2L, yearMonth = "2026-09", amount = 30000L)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(2, budgets.size)
    }

    @Test
    fun `different months keep separate budgets`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 50000L)
        useCase(categoryId = 1L, yearMonth = "2026-10", amount = 70000L)

        assertEquals(1, repo.observeCategoryBudgets("2026-09").first().size)
        assertEquals(1, repo.observeCategoryBudgets("2026-10").first().size)
        assertEquals(70000L, repo.observeCategoryBudgets("2026-10").first()[0].amount)
    }
}
