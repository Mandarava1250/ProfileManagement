package com.example.personalassistant.feature.timetable.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 31 第五批：课表网格**同格重叠块**的横向分栏
 *
 * ## 为什么要测这个
 *
 * 网格里每个块原来都是 `.fillMaxWidth()` **满宽**绘制的 ——
 * 同时段的两门课，后画的完全盖住先画的，被盖的那个**点不到**，
 * 用户以为课表里没有那门课。
 *
 * 现在按「时间区间相交」分组，组内并列平分宽度。
 * 这里守住：
 * - 完全重叠的两个块各占一半
 * - 错开 30 分钟的部分重叠也算重叠
 * - 不重叠的两个块各占满宽（**不该被无谓地压窄**）
 * - 首尾相接（A 结束正好是 B 开始）不算重叠
 * - 链式重叠时，栏数取**峰值并发**而不是组内块数
 */
class TimetableOverlapLayoutTest {

    @Test
    fun `完全重叠的两个块各占一半宽`() {
        val columns = assignSlotColumns(
            listOf(
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(8 * 60, 9 * 60),
            )
        )

        assertEquals("两个块", 2, columns.size)
        assertEquals("第一个块占第 0 栏", 0, columns[0].index)
        assertEquals("第一个块总共 2 栏", 2, columns[0].total)
        assertEquals("第二个块占第 1 栏", 1, columns[1].index)
        assertEquals("第二个块总共 2 栏", 2, columns[1].total)
    }

    @Test
    fun `错开三十分钟的部分重叠也算重叠`() {
        val columns = assignSlotColumns(
            listOf(
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(8 * 60 + 30, 9 * 60 + 30),
            )
        )

        assertEquals("部分重叠 → 各占一半", 2, columns[0].total)
        assertEquals(2, columns[1].total)
        assertEquals("两栏不能是同一栏", 0, columns[0].index)
        assertEquals(1, columns[1].index)
    }

    @Test
    fun `不重叠的两个块各占满宽`() {
        val columns = assignSlotColumns(
            listOf(
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(10 * 60, 11 * 60),
            )
        )

        assertEquals("不重叠不该被压窄", 1, columns[0].total)
        assertEquals(1, columns[1].total)
        assertEquals("各自都是第 0 栏", 0, columns[0].index)
        assertEquals(0, columns[1].index)
    }

    @Test
    fun `首尾相接不算重叠`() {
        val columns = assignSlotColumns(
            listOf(
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(9 * 60, 10 * 60),
            )
        )

        assertEquals("A 结束正好 B 开始 → 半开区间，不算重叠", 1, columns[0].total)
        assertEquals(1, columns[1].total)
    }

    @Test
    fun `链式重叠时栏数取峰值并发`() {
        // A(8:00-9:00) B(8:30-9:30) C(9:15-10:00)
        // B 把 A 和 C 连成同一组，但 A 和 C 并不同时开课 → 峰值并发是 2 不是 3
        val columns = assignSlotColumns(
            listOf(
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(8 * 60 + 30, 9 * 60 + 30),
                SlotInterval(9 * 60 + 15, 10 * 60),
            )
        )

        assertEquals("峰值并发 = 2", 2, columns[0].total)
        assertEquals(2, columns[1].total)
        assertEquals(2, columns[2].total)
        assertEquals("A 回到第 0 栏（C 开始时 A 已结束）", 0, columns[0].index)
        assertEquals("B 在第 1 栏", 1, columns[1].index)
        assertEquals("C 复用第 0 栏", 0, columns[2].index)
    }

    @Test
    fun `空列表返回空结果`() {
        assertTrue(assignSlotColumns(emptyList()).isEmpty())
    }

    @Test
    fun `三个完全重叠的块各占三分之一`() {
        val columns = assignSlotColumns(
            listOf(
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(8 * 60, 9 * 60),
                SlotInterval(8 * 60, 9 * 60),
            )
        )

        assertEquals("三个栏", 3, columns[0].total)
        assertEquals(0, columns[0].index)
        assertEquals(1, columns[1].index)
        assertEquals(2, columns[2].index)
    }
}
