package com.example.personalassistant.feature.finance.data.repository

import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.repository.CategoryMergeNotAllowedException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Phase 30 记账改造：**分类合并**的单元测试。
 *
 * 覆盖：
 * 1. 合并的正向语义（流水改指向 / 源分类被删 / 预算累加 / 预算转移 / 源无预算）
 * 2. 合并的拒绝路径（源=目标 / 跨账户 / 跨类型 / 目标不存在 / 源不存在 / 内置分类）
 * 3. 合并的**原子性**（中途失败 → 分类不被删、流水不被改）
 *
 * ## 为什么这些能在 JVM 跑
 *
 * 用 [FakeFinanceRepository]（内存版仓库）。Fake 的合并实现与真库
 * `FinanceDao.mergeCategoryAtomically` 同语义：先算新状态、最后一次性写。
 * 真库的 Room 事务回滚由 androidTest（`CategoryMergeDaoTest`）用真 FK 违约验证。
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * seed 入口（`seedTransaction` / `seedCategoryBudget`）收**元**（Fake 内部转分），
 * 而读回来的领域模型（[com.example.personalassistant.feature.finance.domain.model.CategoryBudget.amount]）
 * 是**分**（Long）—— 所以断言写分：600.0 元 → 60000L。
 */
class CategoryMergeRepositoryTest {

    private val repo = FakeFinanceRepository()

    // ===== 1. 正向语义 =====

    @Test
    fun `合并后源分类的所有流水都改指向目标分类`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")
        repo.seedTransaction(TransactionType.EXPENSE, 12.0, source, "第一杯", 1000L)
        repo.seedTransaction(TransactionType.EXPENSE, 18.0, source, "第二杯", 2000L)
        repo.seedTransaction(TransactionType.EXPENSE, 30.0, target, "正餐", 3000L)

        repo.mergeCategory(sourceId = source, targetId = target)

        val txs = repo.observeAllTransactions().first()
        assertEquals("三笔流水都应在", 3, txs.size)
        assertTrue(
            "源分类的流水应全部改指向目标分类",
            txs.filter { it.id == 1L || it.id == 2L }.all { it.categoryId == target },
        )
        assertEquals("目标自己的流水不动", target, txs.first { it.id == 3L }.categoryId)
    }

    @Test
    fun `合并后源分类被删除`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")

        repo.mergeCategory(sourceId = source, targetId = target)

        val categories = repo.observeCategories().first()
        assertEquals("应只剩目标分类", 1, categories.size)
        assertEquals(target, categories.single().id)
        assertNull(
            "源分类应已删除",
            categories.firstOrNull { it.id == source },
        )
    }

    @Test
    fun `目标同月已有预算时额度累加到目标`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")
        repo.seedCategoryBudget(categoryId = source, yearMonth = "2026-09", amount = 100.0)
        repo.seedCategoryBudget(categoryId = target, yearMonth = "2026-09", amount = 500.0)

        repo.mergeCategory(sourceId = source, targetId = target)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals("同月只应剩一行（源的被吸收）", 1, budgets.size)
        assertEquals(target, budgets.single().categoryId)
        assertEquals("额度应累加", 60000L, budgets.single().amount)
    }

    @Test
    fun `目标同月没有预算时预算行转移到目标`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")
        repo.seedCategoryBudget(categoryId = source, yearMonth = "2026-09", amount = 100.0)

        repo.mergeCategory(sourceId = source, targetId = target)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals("预算行应转移到目标", 1, budgets.size)
        assertEquals(target, budgets.single().categoryId)
        assertEquals("额度不变", 10000L, budgets.single().amount)
    }

    @Test
    fun `源没有预算时目标预算不变`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")
        repo.seedCategoryBudget(categoryId = target, yearMonth = "2026-09", amount = 500.0)

        repo.mergeCategory(sourceId = source, targetId = target)

        val budgets = repo.observeCategoryBudgets("2026-09").first()
        assertEquals(1, budgets.size)
        assertEquals(target, budgets.single().categoryId)
        assertEquals("额度不该变", 50000L, budgets.single().amount)
    }

    @Test
    fun `默认保持目标分类的名字`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")

        repo.mergeCategory(sourceId = source, targetId = target, renameTargetToSource = false)

        val categories = repo.observeCategories().first()
        assertEquals("默认保持目标名", "餐饮", categories.single().name)
    }

    @Test
    fun `勾选后把目标分类改名为源的名字`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")

        repo.mergeCategory(sourceId = source, targetId = target, renameTargetToSource = true)

        val categories = repo.observeCategories().first()
        assertEquals("目标应改名为源的名字", "奶茶", categories.single().name)
    }

    // ===== 2. 拒绝路径 =====

    @Test
    fun `源等于目标被拒绝`() = runTest {
        val category = repo.seedExpenseCategory("餐饮")

        val e = expectMergeRejection {
            repo.mergeCategory(sourceId = category, targetId = category)
        }
        assertEquals(CategoryMergeNotAllowedException.Reason.SAME_CATEGORY, e.reason)
        assertEquals("分类不应被删", 1, repo.observeCategories().first().size)
    }

    @Test
    fun `跨账户的分类被拒绝`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        // 目标属于**别的账户**
        val target = repo.seedCategoryWithAccount(
            name = "别账的餐饮",
            type = TransactionType.EXPENSE,
            accountId = 99L,
        )

        val e = expectMergeRejection {
            repo.mergeCategory(sourceId = source, targetId = target)
        }
        assertEquals(CategoryMergeNotAllowedException.Reason.DIFFERENT_ACCOUNT, e.reason)
        assertEquals("两个分类都应还在", 2, repo.observeCategories().first().size)
    }

    @Test
    fun `跨类型的合并被拒绝`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedIncomeCategory("工资")

        val e = expectMergeRejection {
            repo.mergeCategory(sourceId = source, targetId = target)
        }
        assertEquals(CategoryMergeNotAllowedException.Reason.TYPE_MISMATCH, e.reason)
        assertEquals("两个分类都应还在", 2, repo.observeCategories().first().size)
    }

    @Test
    fun `目标分类不存在被拒绝`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")

        val e = expectMergeRejection {
            repo.mergeCategory(sourceId = source, targetId = 9999L)
        }
        assertEquals(CategoryMergeNotAllowedException.Reason.TARGET_NOT_FOUND, e.reason)
        assertEquals("源分类不应被删", 1, repo.observeCategories().first().size)
    }

    @Test
    fun `源分类不存在被拒绝`() = runTest {
        val target = repo.seedExpenseCategory("餐饮")

        val e = expectMergeRejection {
            repo.mergeCategory(sourceId = 9999L, targetId = target)
        }
        assertEquals(CategoryMergeNotAllowedException.Reason.SOURCE_NOT_FOUND, e.reason)
        assertEquals("目标分类不应被删", 1, repo.observeCategories().first().size)
    }

    @Test
    fun `内置分类作为源被拒绝`() = runTest {
        val source = repo.seedExpenseCategory("餐饮", isDefault = true)
        val target = repo.seedExpenseCategory("日用")

        val e = expectMergeRejection {
            repo.mergeCategory(sourceId = source, targetId = target)
        }
        assertEquals(CategoryMergeNotAllowedException.Reason.SOURCE_IS_DEFAULT, e.reason)
        assertEquals("内置分类不应被删", 2, repo.observeCategories().first().size)
    }

    // ===== 3. 原子性 =====

    @Test
    fun `流水改指向失败时分类不被删且流水不被改`() = runTest {
        val source = repo.seedExpenseCategory("奶茶")
        val target = repo.seedExpenseCategory("餐饮")
        repo.seedTransaction(TransactionType.EXPENSE, 12.0, source, "奶茶", 1000L)

        repo.failOnRepointTransactions = true
        var thrown = false
        try {
            repo.mergeCategory(sourceId = source, targetId = target)
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("应当抛出模拟的失败", thrown)

        // ===== 关键不变量：失败后什么都没变 =====
        val categories = repo.observeCategories().first()
        assertEquals("源分类不能被删（否则流水就成了孤儿行）", 2, categories.size)
        assertTrue("源分类应还在", categories.any { it.id == source })
        val txs = repo.observeAllTransactions().first()
        assertEquals("流水不该被改指向", source, txs.single().categoryId)
    }

    // ===== helpers =====

    private suspend fun expectMergeRejection(block: suspend () -> Unit): CategoryMergeNotAllowedException {
        try {
            block()
        } catch (e: CategoryMergeNotAllowedException) {
            return e
        } catch (e: Exception) {
            fail("应当抛 CategoryMergeNotAllowedException，实际抛了 ${e::class.simpleName}: ${e.message}")
        }
        fail("应当抛 CategoryMergeNotAllowedException，实际没抛")
        error("unreachable")
    }
}
