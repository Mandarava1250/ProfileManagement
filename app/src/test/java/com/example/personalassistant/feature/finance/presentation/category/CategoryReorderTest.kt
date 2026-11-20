package com.example.personalassistant.feature.finance.presentation.category

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 30 记账改造：分类拖拽排序的**纯函数**测试。
 *
 * 这两条规则是拖拽手感的全部：
 * - [CategoryReorder.shouldSwap]：什么时候算「越过一行」
 * - [swapPositions]：换位时两个 id 怎么对调
 *
 * 抽成纯函数就是为了能这样钉死它们 —— 手感规则被改坏时
 * 编译不报错、界面看着也差不多，只有单测能抓住。
 */
class CategoryReorderTest {

    @Test
    fun `位移没过半行时不换位`() {
        assertFalse("位移 9px、行高 20px：没过半行", CategoryReorder.shouldSwap(9f, 20))
    }

    @Test
    fun `位移过半行时换位`() {
        assertTrue("位移 11px、行高 20px：过了半行", CategoryReorder.shouldSwap(11f, 20))
    }

    @Test
    fun `向上拖同样按半行判定`() {
        assertFalse("向上位移 -9px、行高 20px", CategoryReorder.shouldSwap(-9f, 20))
        assertTrue("向上位移 -11px、行高 20px", CategoryReorder.shouldSwap(-11f, 20))
    }

    @Test
    fun `行高未知（0）时不换位`() {
        assertFalse("拿不到行高时不能瞎换", CategoryReorder.shouldSwap(100f, 0))
    }

    @Test
    fun `交换两个 id 的位置`() {
        assertEquals(
            listOf(2L, 1L, 3L),
            listOf(1L, 2L, 3L).swapPositions(1L, 2L),
        )
    }

    @Test
    fun `交换不在列表里的 id 时原样返回`() {
        val order = listOf(1L, 2L, 3L)
        assertEquals(order, order.swapPositions(1L, 99L))
        assertEquals(order, order.swapPositions(99L, 1L))
    }
}
