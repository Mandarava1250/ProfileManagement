package com.example.personalassistant.feature.finance.data.repository

import com.example.personalassistant.feature.finance.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase 30 记账改造：**分类拖拽排序**的单元测试。
 *
 * 覆盖：
 * 1. 重排后 `sortOrder` 是**组内连续**的整数
 * 2. 同组内相对顺序按新顺序
 * 3. **不同组之间互不影响**
 * 4. `sortOrder` 重复的旧数据在重排后被修复
 * 5. 重排后读取顺序确实变了（DAO 按 `sortOrder` 排序）
 *
 * ## 为什么能在 JVM 跑
 *
 * 用 [FakeFinanceRepository]。Fake 的 `observeCategories()` 按
 * `(type, sortOrder, id)` 排序 —— 与真库 DAO 的 `ORDER BY type, sortOrder` 同构，
 * 所以「重排有没有生效」在 JVM 里是**看得见**的。
 * 真 SQL 的排序由 androidTest（`CategoryReorderDaoTest`）验证。
 */
class CategoryReorderRepositoryTest {

    private val repo = FakeFinanceRepository()

    @Test
    fun `重排后 sortOrder 是组内连续的整数`() = runTest {
        val a = repo.seedExpenseCategory("A", sortOrder = 10)
        val b = repo.seedExpenseCategory("B", sortOrder = 20)
        val c = repo.seedExpenseCategory("C", sortOrder = 30)

        repo.reorderCategories(TransactionType.EXPENSE, listOf(c, a, b))

        val orders = repo.observeCategories().first().map { it.sortOrder }
        assertEquals("组内应是 0,1,2", listOf(0, 1, 2), orders)
    }

    @Test
    fun `同组内相对顺序按新顺序`() = runTest {
        val a = repo.seedExpenseCategory("A", sortOrder = 0)
        val b = repo.seedExpenseCategory("B", sortOrder = 1)
        val c = repo.seedExpenseCategory("C", sortOrder = 2)

        repo.reorderCategories(TransactionType.EXPENSE, listOf(c, b, a))

        val names = repo.observeCategories().first().map { it.name }
        assertEquals(listOf("C", "B", "A"), names)
    }

    @Test
    fun `不同组之间互不影响`() = runTest {
        val e1 = repo.seedExpenseCategory("支出1", sortOrder = 0)
        val e2 = repo.seedExpenseCategory("支出2", sortOrder = 1)
        val i1 = repo.seedIncomeCategory("收入1", sortOrder = 0)
        val i2 = repo.seedIncomeCategory("收入2", sortOrder = 1)

        // 只重排支出组
        repo.reorderCategories(TransactionType.EXPENSE, listOf(e2, e1))

        val categories = repo.observeCategories().first()
        assertEquals(
            "支出组应已换序",
            listOf("支出2", "支出1"),
            categories.filter { it.type == TransactionType.EXPENSE }.map { it.name },
        )
        assertEquals(
            "收入组不该被动到（顺序与 sortOrder 都保持原样）",
            listOf("收入1", "收入2"),
            categories.filter { it.type == TransactionType.INCOME }.map { it.name },
        )
        assertEquals(
            "收入组的 sortOrder 不该变",
            listOf(0, 1),
            categories.filter { it.type == TransactionType.INCOME }.map { it.sortOrder },
        )
        assertEquals(
            "收入组的 id 不该变",
            listOf(i1, i2),
            categories.filter { it.type == TransactionType.INCOME }.map { it.id },
        )
    }

    @Test
    fun `sortOrder 重复的旧数据在重排后被修复`() = runTest {
        // 历史脏数据：两个分类的 sortOrder 一样（都是 3），还有一个是 99
        val a = repo.seedExpenseCategory("A", sortOrder = 3)
        val b = repo.seedExpenseCategory("B", sortOrder = 3)
        val c = repo.seedExpenseCategory("C", sortOrder = 99)

        repo.reorderCategories(TransactionType.EXPENSE, listOf(c, b, a))

        val orders = repo.observeCategories().first().map { it.sortOrder }
        assertEquals("重复值应被修成 0,1,2", listOf(0, 1, 2), orders)
        assertEquals("不该再有重复的 sortOrder", orders.size, orders.toSet().size)
    }

    @Test
    fun `重排后读取顺序确实变了`() = runTest {
        val a = repo.seedExpenseCategory("A", sortOrder = 0)
        val b = repo.seedExpenseCategory("B", sortOrder = 1)

        assertEquals(listOf("A", "B"), repo.observeCategories().first().map { it.name })

        repo.reorderCategories(TransactionType.EXPENSE, listOf(b, a))

        assertEquals(
            "按 sortOrder 读出来的顺序应已改变",
            listOf("B", "A"),
            repo.observeCategories().first().map { it.name },
        )
    }

    @Test
    fun `只传部分 id 时未传的分类按原相对顺序补到末尾且一个都不丢`() = runTest {
        val a = repo.seedExpenseCategory("A", sortOrder = 0)
        val b = repo.seedExpenseCategory("B", sortOrder = 1)
        val c = repo.seedExpenseCategory("C", sortOrder = 2)

        // 只给 [c, a]（漏了 b）
        repo.reorderCategories(TransactionType.EXPENSE, listOf(c, a))

        val categories = repo.observeCategories().first()
        assertEquals("一个分类都不能丢", 3, categories.size)
        assertEquals(
            "未传的分类按原相对顺序补在末尾",
            listOf("C", "A", "B"),
            categories.map { it.name },
        )
        assertEquals(listOf(0, 1, 2), categories.map { it.sortOrder })
    }
}
