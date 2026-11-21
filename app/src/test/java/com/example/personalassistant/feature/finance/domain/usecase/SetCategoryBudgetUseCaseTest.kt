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
            useCase(categoryId = 1L, yearMonth = "2026-09", amount = -1.0)
            fail("Expected IllegalArgumentException for negative amount")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("负数"))
        }
    }

    @Test
    fun `positive amount is persisted`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 500.0)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(1, budgets.size)
        assertEquals(1L, budgets[0].categoryId)
        assertEquals(500.0, budgets[0].amount, 0.0)
    }

    @Test
    fun `zero amount clears the budget instead of storing a zero row`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 500.0)
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 0.0)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertTrue("额度清零后不该留下 0 元的那一行", budgets.isEmpty())
    }

    @Test
    fun `setting the same category and month again overwrites`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 500.0)
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 800.0)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(1, budgets.size)
        assertEquals(800.0, budgets[0].amount, 0.0)
    }

    @Test
    fun `different categories keep separate budgets`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 500.0)
        useCase(categoryId = 2L, yearMonth = "2026-09", amount = 300.0)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(2, budgets.size)
    }

    @Test
    fun `different months keep separate budgets`() = runTest {
        useCase(categoryId = 1L, yearMonth = "2026-09", amount = 500.0)
        useCase(categoryId = 1L, yearMonth = "2026-10", amount = 700.0)

        assertEquals(1, repo.observeCategoryBudgets("2026-09").first().size)
        assertEquals(1, repo.observeCategoryBudgets("2026-10").first().size)
        assertEquals(700.0, repo.observeCategoryBudgets("2026-10").first()[0].amount, 0.0)
    }
}
