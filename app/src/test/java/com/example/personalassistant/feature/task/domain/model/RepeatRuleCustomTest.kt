package com.example.personalassistant.feature.task.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepeatRuleCustomTest {
    @Test
    fun `周间隔跳过非重复周并在间隔周生成所选星期`() {
        val anchor = LocalDate.of(2026, 1, 5) // 周一
        val rule = RepeatRule(RepeatType.WEEKLY, interval = 2, days = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
        assertEquals(LocalDate.of(2026, 1, 8), rule.nextOccurrence(anchor, anchor))
        assertEquals(LocalDate.of(2026, 1, 19), rule.nextOccurrence(LocalDate.of(2026, 1, 8), anchor))
    }

    @Test
    fun `月末在短月取月末并在长月恢复原始日`() {
        val anchor = LocalDate.of(2026, 1, 31)
        val rule = RepeatRule(RepeatType.MONTHLY)
        val february = rule.nextOccurrence(anchor, anchor)
        assertEquals(LocalDate.of(2026, 2, 28), february)
        assertEquals(LocalDate.of(2026, 3, 31), rule.nextOccurrence(february!!, anchor))
    }

    @Test
    fun `闰日按年重复回到闰年或取二月最后一天`() {
        val anchor = LocalDate.of(2024, 2, 29)
        val rule = RepeatRule(RepeatType.YEARLY)
        val next = rule.nextOccurrence(anchor, anchor)
        assertEquals(LocalDate.of(2025, 2, 28), next)
        assertEquals(LocalDate.of(2028, 2, 29), rule.nextOccurrence(LocalDate.of(2027, 2, 28), anchor))
    }

    @Test
    fun `结束日期与次数由调用方分别判断`() {
        val anchor = LocalDate.of(2026, 1, 1)
        val rule = RepeatRule(RepeatType.DAILY).copy(endDate = LocalDate.of(2026, 1, 2))
        assertEquals(LocalDate.of(2026, 1, 2), rule.nextOccurrence(anchor, anchor))
        assertNull(rule.nextOccurrence(LocalDate.of(2026, 1, 2), anchor))
    }
}
