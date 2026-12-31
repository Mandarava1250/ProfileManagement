package com.example.personalassistant.feature.timetable.presentation.components

import androidx.compose.ui.unit.dp
import com.example.personalassistant.feature.timetable.shouldExpandTodayCoursesDrawer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableLayoutMetricsTest {

    @Test
    fun `手机宽度下时间线列宽保持可读并能横向滚动`() {
        val widths = timelineColumnWidths(316.dp)
        assertEquals(96.dp, widths.regular)
        assertEquals(96.dp, widths.last)
        assertTrue(TIMELINE_MIN_DAY_WIDTH * 7f > 316.dp)
    }

    @Test
    fun `宽屏下时间线列宽扩展为正好铺满七天`() {
        val widths = timelineColumnWidths(756.dp)
        assertEquals(108.dp, widths.regular)
        assertEquals(108.dp, widths.last)
    }

    @Test
    fun `不足一整 dp 的余量补到最后一列`() {
        val widths = timelineColumnWidths(760.dp)
        assertEquals(108.dp, widths.regular)
        assertEquals(112.dp, widths.last)
        assertEquals(760f, widths.regular.value * 6f + widths.last.value)
    }

    @Test
    fun `今日课程超过半高才启用全屏拉伸`() {
        assertFalse(shouldExpandTodayCoursesDrawer(80, 500, 600))
        assertTrue(shouldExpandTodayCoursesDrawer(80, 540, 600))
        assertFalse(shouldExpandTodayCoursesDrawer(80, 0, 600))
    }
}
