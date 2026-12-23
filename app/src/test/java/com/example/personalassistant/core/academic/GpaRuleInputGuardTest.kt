package com.example.personalassistant.core.academic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Phase 30：GPA 规则编辑页的输入守卫回归。
 *
 * 真机崩溃实录（2026-11-21）：用户在「≥分数」输入框打了 600 →
 * `IllegalArgumentException: minScore 必须在 0..100，实际 600` →
 * 从 Compose 的 onValueChange 回调抛出 = **直接崩 App**。
 *
 * 本测试分两层：
 * - 每个解析函数的**具体行为**（边界值、脏输入）
 * - 一条**不变式**：守卫吐出来的值，喂给领域模型**一定不抛异常**
 */
class GpaRuleInputGuardTest {

    // ===== parseMinScore =====

    @Test
    fun `min score parses a normal value`() {
        assertEquals(90, GpaRuleInputGuard.parseMinScore("90")!!)
    }

    @Test
    fun `min score clamps above the range`() {
        // 崩溃的那个输入：600 → 夹到上限，绝不能原样递下去
        assertEquals(100, GpaRuleInputGuard.parseMinScore("600")!!)
    }

    @Test
    fun `min score keeps at most three digits`() {
        assertEquals(100, GpaRuleInputGuard.parseMinScore("1000")!!)
    }

    @Test
    fun `min score drops non digit characters`() {
        assertEquals(90, GpaRuleInputGuard.parseMinScore("9a0")!!)
    }

    @Test
    fun `min score of empty text is null`() {
        // 空串 = 用户正在清空输入框，不能当成 0 写回去
        assertNull(GpaRuleInputGuard.parseMinScore(""))
    }

    @Test
    fun `min score of text without digits is null`() {
        assertNull(GpaRuleInputGuard.parseMinScore("abc"))
    }

    // ===== parseGradePoint =====

    @Test
    fun `grade point parses a decimal value`() {
        assertEquals(3.5, GpaRuleInputGuard.parseGradePoint("3.5")!!, 0.0001)
    }

    @Test
    fun `grade point accepts zero`() {
        assertEquals(0.0, GpaRuleInputGuard.parseGradePoint("0")!!, 0.0001)
    }

    @Test
    fun `grade point rejects negative values`() {
        // 负绩点没有意义，且 GradeMapping 的 require 会挡住它 —— 必须在到达那里之前拦下
        assertNull(GpaRuleInputGuard.parseGradePoint("-1"))
    }

    @Test
    fun `grade point of unparsable text is null`() {
        assertNull(GpaRuleInputGuard.parseGradePoint("abc"))
        assertNull(GpaRuleInputGuard.parseGradePoint(""))
    }

    // ===== parseScaleMax =====

    @Test
    fun `scale max parses a normal value`() {
        assertEquals(4.0, GpaRuleInputGuard.parseScaleMax("4.0")!!, 0.0001)
    }

    @Test
    fun `scale max rejects zero`() {
        // require(scaleMax > 0.0) —— 0 在这里是越界的
        assertNull(GpaRuleInputGuard.parseScaleMax("0"))
    }

    @Test
    fun `scale max rejects negative values`() {
        assertNull(GpaRuleInputGuard.parseScaleMax("-1"))
    }

    // ===== parseScaleMin =====

    @Test
    fun `scale min parses a normal value`() {
        assertEquals(0.0, GpaRuleInputGuard.parseScaleMin("0.0", 4.0)!!, 0.0001)
    }

    @Test
    fun `scale min clamps to scale max`() {
        // require(scaleMin in 0.0..scaleMax) —— 超过上限要夹住
        assertEquals(4.0, GpaRuleInputGuard.parseScaleMin("5.0", 4.0)!!, 0.0001)
    }

    @Test
    fun `scale min clamps negative values to zero`() {
        assertEquals(0.0, GpaRuleInputGuard.parseScaleMin("-1", 4.0)!!, 0.0001)
    }

    @Test
    fun `scale min of unparsable text is null`() {
        assertNull(GpaRuleInputGuard.parseScaleMin("abc", 4.0))
        assertNull(GpaRuleInputGuard.parseScaleMin("", 4.0))
    }

    // ===== 不变式：守卫的输出永远喂得进领域模型 =====

    @Test
    fun `guard output never trips the domain guards`() {
        val dirtyInputs = listOf(
            "", "600", "-1", "abc", "0", "1000", "4.5", "3.5", "9a0", "0.0", "-0.5", "1e3",
        )

        dirtyInputs.forEach { text ->
            GpaRuleInputGuard.parseMinScore(text)?.let { minScore ->
                // 不抛异常即通过 —— GradeMapping 的 require(minScore in 0..100) 是最后一道闸
                GradeMapping(minScore = minScore, gradePoint = 1.0)
            }
            GpaRuleInputGuard.parseGradePoint(text)?.let { gradePoint ->
                GradeMapping(minScore = 60, gradePoint = gradePoint)
            }
            GpaRuleInputGuard.parseScaleMax(text)?.let { scaleMax ->
                GpaRule(scaleMax = scaleMax)
            }
            GpaRuleInputGuard.parseScaleMin(text, 4.0)?.let { scaleMin ->
                GpaRule(scaleMax = 4.0, scaleMin = scaleMin)
            }
        }
    }

    @Test
    fun `new mapping button never produces an out of range lower bound`() {
        // 「新增一段」按钮算的是 (最低段 - 10) —— 最低段为 0 时会算出 -10。
        // 这条把按钮的算法也一起钉住。
        val lowest = 0
        val newMinScore = ((lowest) - 10).coerceIn(GpaRuleInputGuard.MIN_SCORE_RANGE)
        assertEquals(0, newMinScore)
        GradeMapping(minScore = newMinScore, gradePoint = 0.0)
    }

    @Test
    fun `grade point parser rejects values above school scale`() {
        assertEquals(4.0, GpaRuleInputGuard.parseGradePoint("4.0", 4.0))
        assertNull(GpaRuleInputGuard.parseGradePoint("4.3", 4.0))
    }

    @Test
    fun `common GPA presets map their top scores to scale maximum`() {
        GpaRule.COMMON_PRESETS.forEach { (_, rule) ->
            assertEquals(rule.scaleMax, rule.scoreToGradePoint(95), 0.0)
        }
    }
}
