package com.example.personalassistant.feature.timetable.presentation.edit

import org.junit.Assert.assertEquals
import org.junit.Test

class WeeksSummaryTest {

    @Test
    fun `连续周显示范围`() {
        assertEquals("第 1–16 周", formatWeeksSummary("1-16"))
    }

    @Test
    fun `隔周显示单双周摘要`() {
        assertEquals("第 2–16 周（双周）", formatWeeksSummary("2,4,6,8,10,12,14,16"))
        assertEquals("第 1–15 周（单周）", formatWeeksSummary("1,3,5,7,9,11,13,15"))
    }

    @Test
    fun `未选周时返回必填`() {
        assertEquals("必填", formatWeeksSummary(null))
        assertEquals("必填", formatWeeksSummary(""))
    }
}
