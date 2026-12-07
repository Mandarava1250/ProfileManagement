package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.repository.BuiltInCategoryException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase 30 记账改造：内置分类不可删除 —— **数据层**守卫
 *
 * ## 为什么要单独测这一条
 *
 * 「内置分类（`isDefault = true`）不可删除」这条规则，以前**只活在 UI 层**
 * —— 分类管理页对内置分类不显示删除按钮。
 *
 * UI 不是防线。任何绕过界面的调用（备份导入、将来的自动化）都能删掉它，
 * 而内置分类只在「首次建库」与「新建账户」时 seed —— 删掉之后
 * **没有任何路径会把它补回来**。
 *
 * 所以守卫必须落在数据层，并且要有测试守着 ——
 * 否则哪天有人「顺手」把守卫挪回 UI 层，没有一条测试会红。
 */
class BuiltInCategoryGuardTest {

    private lateinit var repo: FakeFinanceRepository
    private lateinit var useCase: DeleteCategoryUseCase

    @Before
    fun setup() {
        repo = FakeFinanceRepository()
        useCase = DeleteCategoryUseCase(repo)
    }

    @Test
    fun `删除内置分类被拒绝`() = runTest {
        val id = repo.upsertCategory(
            FinanceCategory(
                id = 0L,
                name = "餐饮",
                type = TransactionType.EXPENSE,
                isDefault = true,
            )
        )

        val result = useCase(id)

        assertTrue("内置分类不该被删掉", result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue("expected BuiltInCategoryException, got $ex", ex is BuiltInCategoryException)
        assertEquals(id, (ex as BuiltInCategoryException).categoryId)
        assertEquals("餐饮", ex.categoryName)

        // 分类还在
        assertEquals(1, repo.observeCategories().first().size)
    }

    @Test
    fun `删除非内置分类正常`() = runTest {
        val id = repo.upsertCategory(
            FinanceCategory(
                id = 0L,
                name = "奶茶",
                type = TransactionType.EXPENSE,
                isDefault = false,
            )
        )

        val result = useCase(id)

        assertTrue("自定义分类应该能删：${result.exceptionOrNull()}", result.isSuccess)
        assertTrue(repo.observeCategories().first().isEmpty())
    }

    @Test
    fun `内置分类被拒的判定与分类合并的说法一致`() = runTest {
        // 分类合并那笔已经用 SOURCE_IS_DEFAULT 挡了「合并掉内置分类」，
        // 删除这边是同一件事（内置分类不可被移除）——
        // 两处都指向 isDefault，不该各讲一套。
        val id = repo.upsertCategory(
            FinanceCategory(
                id = 0L,
                name = "交通",
                type = TransactionType.EXPENSE,
                isDefault = true,
            )
        )

        val ex = useCase(id).exceptionOrNull()
        assertTrue(ex is BuiltInCategoryException)
        assertEquals(true, (ex as BuiltInCategoryException).categoryName.isNotBlank())
    }
}
