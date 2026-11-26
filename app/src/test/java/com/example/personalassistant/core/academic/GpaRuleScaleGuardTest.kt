package com.example.personalassistant.core.academic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 31 · 2.1 输入守卫的回归测试
 *
 * 覆盖三件以前会**静默**出错的事：
 *
 * 1. `Infinity` 从 `toDoubleOrNull()` 里漏过去（它返回 Infinity 而不是 null），
 *    而 `Infinity >= 0.0` 成立 → 无限制的绩点/分数段能一路落库；
 * 2. `parseMinScore("89.5")` 被「过滤非数字字符」改写成 **100**（满分）；
 * 3. `GpaRule(gradingScale = emptyList())` 得到一张空表，
 *    于是**所有分数都退回 scaleMin**（绩点全是 0），而没有任何报错。
 */
class GpaRuleScaleGuardTest {

    // ===== NaN / Infinity 守卫 =====

    @Test
    fun `grade point rejects Infinity`() {
        // 旧实现 `takeIf { it >= 0.0 }` 对 Infinity 成立 → 放行
        assertNull(GpaRuleInputGuard.parseGradePoint("Infinity"))
    }

    @Test
    fun `grade point rejects NaN`() {
        assertNull(GpaRuleInputGuard.parseGradePoint("NaN"))
    }

    @Test
    fun `scale max rejects Infinity`() {
        assertNull(GpaRuleInputGuard.parseScaleMax("Infinity"))
    }

    @Test
    fun `scale max rejects NaN`() {
        assertNull(GpaRuleInputGuard.parseScaleMax("NaN"))
    }

    @Test
    fun `scale min rejects Infinity`() {
        // coerceIn 对 Infinity 不报错，会把它夹到 scaleMax —— 看起来"正常"，
        // 但输入本身非法，必须在这里挡掉
        assertNull(GpaRuleInputGuard.parseScaleMin("Infinity", 4.0))
    }

    @Test
    fun `scale min rejects NaN`() {
        assertNull(GpaRuleInputGuard.parseScaleMin("NaN", 4.0))
    }

    @Test
    fun `grade point still parses a normal value`() {
        assertEquals(3.5, GpaRuleInputGuard.parseGradePoint("3.5")!!, 0.0001)
    }

    // ===== 小数分数不再被改写成 100 =====

    @Test
    fun `min score of a decimal is truncated instead of clamped to the top`() {
        // 旧实现："89.5" → 过滤成 "895" → 夹到 100（满分）
        assertEquals(89, GpaRuleInputGuard.parseMinScore("89.5")!!)
    }

    @Test
    fun `min score of another decimal is truncated`() {
        assertEquals(59, GpaRuleInputGuard.parseMinScore("59.9")!!)
    }

    @Test
    fun `min score still clamps an out of range integer`() {
        // 保持既有行为：600 → 100（绝不能原样递给 GradeMapping 的 require）
        assertEquals(100, GpaRuleInputGuard.parseMinScore("600")!!)
    }

    @Test
    fun `min score still drops non digit characters`() {
        assertEquals(90, GpaRuleInputGuard.parseMinScore("9a0")!!)
    }

    @Test
    fun `min score of empty text is still null`() {
        assertNull(GpaRuleInputGuard.parseMinScore(""))
    }

    // ===== GpaRule：空分数段表兜底 =====

    @Test
    fun `empty grading scale falls back to the default scale`() {
        // 旧实现：空表 → scoreToGradePoint 永远匹配不到 → 全部退回 scaleMin（0.0 绩点）
        val rule = GpaRule(gradingScale = emptyList())
        assertEquals(4.0, rule.scoreToGradePoint(95), 0.0001)
        assertEquals(3.0, rule.scoreToGradePoint(85), 0.0001)
        assertEquals(1.0, rule.scoreToGradePoint(65), 0.0001)
    }

    @Test
    fun `effective grading scale is the default one when empty`() {
        val rule = GpaRule(gradingScale = emptyList())
        assertEquals(GpaRule.DEFAULT_GRADING_SCALE, rule.effectiveGradingScale)
    }

    @Test
    fun `effective grading scale keeps the given list`() {
        val custom = listOf(GradeMapping(90, 4.3))
        val rule = GpaRule(scaleMax = 4.3, gradingScale = custom)
        assertEquals(custom, rule.effectiveGradingScale)
    }

    // ===== GpaRule：gradePoint 不能超过 scaleMax =====

    @Test
    fun `a grade point above scale max is rejected`() {
        val error = runCatching {
            GpaRule(scaleMax = 4.0, gradingScale = listOf(GradeMapping(90, 4.5)))
        }.exceptionOrNull()
        assertTrue("绩点超过满分绩点应该被拒", error is IllegalArgumentException)
    }

    @Test
    fun `a grade point equal to scale max is allowed`() {
        val rule = GpaRule(scaleMax = 4.0, gradingScale = listOf(GradeMapping(90, 4.0)))
        assertEquals(4.0, rule.scoreToGradePoint(95), 0.0001)
    }

    @Test
    fun `scale max rejects infinity in the rule itself`() {
        val error = runCatching { GpaRule(scaleMax = Double.POSITIVE_INFINITY) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `grade mapping rejects a non finite grade point`() {
        val error = runCatching { GradeMapping(90, Double.POSITIVE_INFINITY) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
