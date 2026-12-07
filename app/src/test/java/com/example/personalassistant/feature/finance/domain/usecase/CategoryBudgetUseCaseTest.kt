package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.core.category.DuplicateCategoryNameException
import com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分类预算的用例级测试（Phase 32 G9）
 *
 * 覆盖三件以前没有用例守着的事：
 * - 额度为负 / 为 0 的边界（[SetCategoryBudgetUseCase]）
 * - 跨月沿用的语义（[CopyPrevMonthCategoryBudgetsUseCase]）—— **只补本月没有的**
 * - 记账侧新增的重名校验（[UpsertCategoryUseCase]，Phase 32 C3）
 */
class CategoryBudgetUseCaseTest {

    private val repo = FakeFinanceRepository()

    // ================= 额度边界 =================

    @Test
    fun `negative amount is rejected`() {
        val useCase = SetCategoryBudgetUseCase(repo)
        assertThrows(IllegalArgumentException::class.java) {
            runTest { useCase(categoryId = 1L, yearMonth = "2026-12", amount = -1L) }
        }
    }

    @Test
    fun `zero amount clears the budget`() = runTest {
        val useCase = SetCategoryBudgetUseCase(repo)
        useCase(categoryId = 1L, yearMonth = "2026-12", amount = 50_000L)
        assertEquals(1, repo.observeCategoryBudgets("2026-12").first().size)

        // 0 = 清除这一行（用户把输入框清空）
        useCase(categoryId = 1L, yearMonth = "2026-12", amount = 0L)
        assertTrue(repo.observeCategoryBudgets("2026-12").first().isEmpty())
    }

    @Test
    fun `positive amount is stored`() = runTest {
        val useCase = SetCategoryBudgetUseCase(repo)
        useCase(categoryId = 7L, yearMonth = "2026-12", amount = 50_000L)

        val rows = repo.observeCategoryBudgets("2026-12").first()
        assertEquals(1, rows.size)
        assertEquals(7L, rows[0].categoryId)
        assertEquals(50_000L, rows[0].amount)
    }

    @Test
    fun `budgets are scoped to their own month`() = runTest {
        val useCase = SetCategoryBudgetUseCase(repo)
        useCase(categoryId = 1L, yearMonth = "2026-11", amount = 30_000L)
        useCase(categoryId = 1L, yearMonth = "2026-12", amount = 40_000L)

        assertEquals(30_000L, repo.observeCategoryBudgets("2026-11").first().single().amount)
        assertEquals(40_000L, repo.observeCategoryBudgets("2026-12").first().single().amount)
    }

    // ================= 跨月沿用 =================

    @Test
    fun `copies only the budgets missing this month`() = runTest {
        val set = SetCategoryBudgetUseCase(repo)
        // 上月：两个分类都有额度
        set(categoryId = 1L, yearMonth = "2026-11", amount = 10_000L)
        set(categoryId = 2L, yearMonth = "2026-11", amount = 20_000L)
        // 本月：只有一个分类已经设了额度（而且值不同）
        set(categoryId = 1L, yearMonth = "2026-12", amount = 99_000L)

        val copied = CopyPrevMonthCategoryBudgetsUseCase(repo)("2026-12")

        // 只补了缺的那个（分类 2）
        assertEquals(1, copied)
        val rows = repo.observeCategoryBudgets("2026-12").first().associateBy { it.categoryId }
        assertEquals(2, rows.size)
        // 本月原有的那个**没被覆盖** —— 那是用户刚设的
        assertEquals(99_000L, rows[1L]?.amount)
        // 补上的那个跟上月一样
        assertEquals(20_000L, rows[2L]?.amount)
    }

    @Test
    fun `nothing to copy when previous month is empty`() = runTest {
        val copied = CopyPrevMonthCategoryBudgetsUseCase(repo)("2026-12")
        assertEquals(0, copied)
        assertTrue(repo.observeCategoryBudgets("2026-12").first().isEmpty())
    }

    @Test
    fun `copies across a year boundary`() = runTest {
        val set = SetCategoryBudgetUseCase(repo)
        set(categoryId = 3L, yearMonth = "2025-12", amount = 15_000L)

        val copied = CopyPrevMonthCategoryBudgetsUseCase(repo)("2026-01")
        assertEquals(1, copied)
        assertEquals(15_000L, repo.observeCategoryBudgets("2026-01").first().single().amount)
    }
}

/**
 * 记账侧分类的**重名校验**（Phase 32 C3 + G9）
 *
 * 日历那边一直有这条校验，记账这边是 Phase 32 才补上的 ——
 * 用例守的是「同名的新建会被拒绝」「改名成自己的名字不会被拒」。
 */
class UpsertCategoryDuplicateNameTest {

    private val repo = FakeFinanceRepository()

    private fun expenseCategory(id: Long = 0L, name: String) = FinanceCategory(
        id = id,
        name = name,
        type = TransactionType.EXPENSE,
    )

    @Test
    fun `duplicate name in the same group is rejected`() = runTest {
        val useCase = UpsertCategoryUseCase(repo)
        useCase(expenseCategory(name = "餐饮"))

        // 手动捕获而不是 assertThrows + runTest 嵌套：
        // runTest 会把测试体里未捕获的异常包一层 IllegalStateException 再抛，
        // 那样 assertThrows(IllegalArgumentException) 就永远匹配不上。
        val thrown = runCatching { useCase(expenseCategory(name = "餐饮")) }.exceptionOrNull()
        assertTrue(thrown is DuplicateCategoryNameException)
        assertEquals("已存在同名分类：餐饮", thrown?.message)
    }

    @Test
    fun `same name in a different group is allowed`() = runTest {
        val useCase = UpsertCategoryUseCase(repo)
        useCase(expenseCategory(name = "餐饮"))

        // 收入组也叫「餐饮」—— 两组在界面上是分开显示的，撞名不造成困扰
        val income = FinanceCategory(id = 0L, name = "餐饮", type = TransactionType.INCOME)
        useCase(income)
        assertEquals(2, repo.observeCategories().first().size)
    }

    @Test
    fun `renaming to its own name is allowed`() = runTest {
        val useCase = UpsertCategoryUseCase(repo)
        val id = useCase(expenseCategory(name = "餐饮"))

        // 改成自己原来的名字（trim 之后一样）—— 不该被判成重名
        val renamed = useCase(expenseCategory(id = id, name = "  餐饮  "))
        assertEquals(id, renamed)
    }

    @Test
    fun `name is trimmed before being stored`() = runTest {
        val useCase = UpsertCategoryUseCase(repo)
        useCase(expenseCategory(name = "  餐饮  "))
        assertEquals("餐饮", repo.observeCategories().first().single().name)
    }

    @Test
    fun `blank name is rejected`() = runTest {
        val useCase = UpsertCategoryUseCase(repo)
        // 手动捕获（同上：runTest 会把异常包一层）
        val thrown = runCatching { useCase(expenseCategory(name = "   ")) }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        assertEquals("分类名不能为空", thrown?.message)
    }
}
