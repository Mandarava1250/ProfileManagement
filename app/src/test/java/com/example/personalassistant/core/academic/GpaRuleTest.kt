package com.example.personalassistant.core.academic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * GPA 规则模型测试
 *
 * 覆盖（Phase 12）：
 * - 默认转换表 / score→gradePoint / 边界值 / scaleMin 校验
 *
 * 覆盖（Phase 30）：
 * - gradePoint→minScore 反查（多段同绩点取最高 minScore / 找不到返回 null）
 * - isGradePointInRange（绩点区间跟着学校制式走：5.0 制下 4.5 合法）
 */
class GpaRuleTest {

    @Test
    fun `默认是 4_0 制`() {
        val r = GpaRule.DEFAULT
        assertEquals(4.0, r.scaleMax, 0.0)
        assertEquals(0.0, r.scaleMin, 0.0)
        assertEquals(4, r.gradingScale.size)
        assertEquals(GradeMapping(90, 4.0), r.gradingScale[0])
        assertEquals(GradeMapping(60, 1.0), r.gradingScale[3])
    }

    @Test
    fun `scoreToGradePoint - 高分区匹配`() {
        val r = GpaRule.DEFAULT
        assertEquals(4.0, r.scoreToGradePoint(95), 0.0)
        assertEquals(4.0, r.scoreToGradePoint(90), 0.0) // 边界 90
    }

    @Test
    fun `scoreToGradePoint - 中间档匹配`() {
        val r = GpaRule.DEFAULT
        assertEquals(3.0, r.scoreToGradePoint(85), 0.0)
        assertEquals(3.0, r.scoreToGradePoint(80), 0.0) // 边界 80
        assertEquals(2.0, r.scoreToGradePoint(75), 0.0)
        assertEquals(1.0, r.scoreToGradePoint(60), 0.0) // 边界 60
    }

    @Test
    fun `scoreToGradePoint - 低于最低段落落回 scaleMin`() {
        val r = GpaRule.DEFAULT
        assertEquals(0.0, r.scoreToGradePoint(59), 0.0)
        assertEquals(0.0, r.scoreToGradePoint(0), 0.0)
    }

    @Test
    fun `5_0 制 scaleMax=5`() {
        val r = GpaRule(scaleMax = 5.0, scaleMin = 0.0, gradingScale = listOf(
            GradeMapping(90, 5.0),
            GradeMapping(80, 4.0),
            GradeMapping(70, 3.0),
            GradeMapping(60, 2.0),
        ))
        assertEquals(5.0, r.scoreToGradePoint(95), 0.0)
        assertEquals(2.0, r.scoreToGradePoint(60), 0.0)
        assertEquals(0.0, r.scoreToGradePoint(50), 0.0)
    }

    @Test
    fun `scaleMin 必须 小于等于 scaleMax 否则抛异常`() {
        try {
            GpaRule(scaleMax = 3.0, scaleMin = 4.0)
            fail("应该抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("scaleMin"))
        }
    }

    @Test
    fun `scaleMax 必须 大于 0 否则抛异常`() {
        try {
            GpaRule(scaleMax = 0.0)
            fail("应该抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("scaleMax"))
        }
    }

    @Test
    fun `GradeMapping minScore 越界抛异常`() {
        try {
            GradeMapping(minScore = 101, gradePoint = 4.0)
            fail()
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("minScore"))
        }
        try {
            GradeMapping(minScore = -1, gradePoint = 4.0)
            fail()
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("minScore"))
        }
    }

    @Test
    fun `GradeMapping 绩点不能为负`() {
        try {
            GradeMapping(minScore = 80, gradePoint = -0.1)
            fail()
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("gradePoint"))
        }
    }

    // ===== Phase 30：绩点 ↔ 分数互转 + 绩点区间判定 =====

    @Test
    fun `gradePointToMinScore - 默认 4_0 制反查分数下界`() {
        val r = GpaRule.DEFAULT
        assertEquals("绩点 4.0 对应 90 分起", 90, r.gradePointToMinScore(4.0))
        assertEquals("绩点 3.0 对应 80 分起", 80, r.gradePointToMinScore(3.0))
        assertEquals("绩点 2.0 对应 70 分起", 70, r.gradePointToMinScore(2.0))
        assertEquals("绩点 1.0 对应 60 分起", 60, r.gradePointToMinScore(1.0))
    }

    @Test
    fun `gradePointToMinScore - 多段映射到同一绩点时取最高 minScore`() {
        // 85 分和 90 分都算 4.0 绩点（有的学校把 85 分以上都算满绩）
        val r = GpaRule(
            scaleMax = 4.0,
            scaleMin = 0.0,
            gradingScale = listOf(
                GradeMapping(85, 4.0),
                GradeMapping(90, 4.0),
                GradeMapping(80, 3.0),
                GradeMapping(60, 1.0),
            ),
        )
        assertEquals("同一绩点取最高的 minScore", 90, r.gradePointToMinScore(4.0))

        // 列表顺序不影响结果（不能取「第一条命中」）
        val reversed = GpaRule(
            scaleMax = 4.0,
            scaleMin = 0.0,
            gradingScale = listOf(
                GradeMapping(90, 4.0),
                GradeMapping(85, 4.0),
                GradeMapping(80, 3.0),
            ),
        )
        assertEquals("同一绩点取最高的 minScore", 90, reversed.gradePointToMinScore(4.0))
    }

    @Test
    fun `gradePointToMinScore - 找不到对应段返回 null`() {
        val r = GpaRule.DEFAULT
        assertNull("3.5 不在转换表里", r.gradePointToMinScore(3.5))
        assertNull("0.0 是兜底值，不在转换表里", r.gradePointToMinScore(0.0))
    }

    @Test
    fun `isGradePointInRange - 默认 4_0 制`() {
        val r = GpaRule.DEFAULT
        assertTrue("满绩 4.0 合法", r.isGradePointInRange(4.0))
        assertTrue("0.0 合法", r.isGradePointInRange(0.0))
        assertFalse("4.5 超出 4.0 制上限", r.isGradePointInRange(4.5))
        assertFalse("负绩点非法", r.isGradePointInRange(-0.1))
    }

    @Test
    fun `isGradePointInRange - 5_0 制下 4_5 合法`() {
        val r = GpaRule(
            scaleMax = 5.0,
            scaleMin = 0.0,
            gradingScale = listOf(
                GradeMapping(90, 5.0),
                GradeMapping(80, 4.0),
                GradeMapping(70, 3.0),
                GradeMapping(60, 2.0),
            ),
        )
        // 本次修复的核心：写死 4.0 上限会让 5.0 制的成绩直接消失
        assertTrue("5.0 制下 4.5 绩点合法", r.isGradePointInRange(4.5))
        assertTrue("5.0 制下满绩 5.0 合法", r.isGradePointInRange(5.0))
        assertFalse("5.0 制下 5.1 仍然越界", r.isGradePointInRange(5.1))
        assertFalse("负绩点非法", r.isGradePointInRange(-0.1))
    }

    // ===== Phase 30：小数分数的换算（Double 重载） =====

    @Test
    fun `scoreToGradePoint 小数版与整数版对整数分数结果一致`() {
        // 分数段下界都是整数 → 两个版本判定的是同一批分数
        val r = GpaRule.DEFAULT
        (0..100).forEach { score ->
            assertEquals(
                "分数 $score 在两个重载下必须一致",
                r.scoreToGradePoint(score),
                r.scoreToGradePoint(score.toDouble()),
                0.0,
            )
        }
    }

    @Test
    fun `scoreToGradePoint 小数版不四舍五入`() {
        // 89.5 四舍五入成 90 → 4.0，但按分数段语义它落在 80 段 → 3.0
        val r = GpaRule.DEFAULT
        assertEquals(3.0, r.scoreToGradePoint(89.5), 0.0)
        assertEquals(3.0, r.scoreToGradePoint(89.999), 0.0)
        assertEquals(4.0, r.scoreToGradePoint(90.0), 0.0)
        assertEquals(4.0, r.scoreToGradePoint(90.001), 0.0)
    }

    @Test
    fun `scoreToGradePoint 小数版低于最低段落落回 scaleMin`() {
        val r = GpaRule.DEFAULT
        assertEquals(0.0, r.scoreToGradePoint(59.9), 0.0)
        assertEquals(0.0, r.scoreToGradePoint(0.0), 0.0)
    }
}
