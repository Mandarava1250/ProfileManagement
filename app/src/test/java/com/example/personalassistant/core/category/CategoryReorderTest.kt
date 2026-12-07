package com.example.personalassistant.core.category

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CategoryReorder] 的排序规则测试（Phase 32 C2）
 *
 * 这段逻辑原来埋在 `FinanceRepositoryImpl` 里，夹着数据库调用，
 * 想验证「拖完到底谁在前」只能连着 Room 一起跑。抽成纯函数后就能直接断言。
 */
class CategoryReorderTest {

    @Test
    fun `empty group yields empty order`() {
        assertEquals(emptyList<Long>(), CategoryReorder.resolveFinalOrder(emptyList(), listOf(1L, 2L)))
    }

    @Test
    fun `given order is respected`() {
        val result = CategoryReorder.resolveFinalOrder(
            groupIds = listOf(1L, 2L, 3L),
            orderedIds = listOf(3L, 1L, 2L),
        )
        assertEquals(listOf(3L, 1L, 2L), result)
    }

    @Test
    fun `missing ids are appended in original relative order`() {
        val result = CategoryReorder.resolveFinalOrder(
            groupIds = listOf(1L, 2L, 3L, 4L),
            orderedIds = listOf(4L),
        )
        assertEquals(listOf(4L, 1L, 2L, 3L), result)
    }

    @Test
    fun `ids outside the group are dropped`() {
        val result = CategoryReorder.resolveFinalOrder(
            groupIds = listOf(1L, 2L),
            orderedIds = listOf(2L, 99L, 1L),
        )
        assertEquals(listOf(2L, 1L), result)
    }

    @Test
    fun `no ids given keeps original order`() {
        val result = CategoryReorder.resolveFinalOrder(
            groupIds = listOf(5L, 6L, 7L),
            orderedIds = emptyList(),
        )
        assertEquals(listOf(5L, 6L, 7L), result)
    }

    @Test
    fun `duplicated ids in input are ignored after the first`() {
        val result = CategoryReorder.resolveFinalOrder(
            groupIds = listOf(1L, 2L),
            orderedIds = listOf(2L, 2L, 1L),
        )
        assertEquals(listOf(2L, 1L), result)
    }
}
