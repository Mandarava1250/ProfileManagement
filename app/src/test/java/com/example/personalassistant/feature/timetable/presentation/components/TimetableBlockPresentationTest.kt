package com.example.personalassistant.feature.timetable.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Test

class TimetableBlockPresentationTest {

    @Test
    fun `宽列矮块显示单行标题和合并元信息`() {
        assertEquals(
            TimetableBlockPresentation(1, TimetableBlockMetaMode.COMBINED),
            timetableBlockPresentation(columnWidthDp = 96f, heightDp = 45f, allowMeta = true),
        )
    }

    @Test
    fun `宽列高块显示两行标题并分行显示地点与教师`() {
        assertEquals(
            TimetableBlockPresentation(2, TimetableBlockMetaMode.SEPARATE),
            timetableBlockPresentation(columnWidthDp = 96f, heightDp = 80f, allowMeta = true),
        )
    }

    @Test
    fun `整周网格窄列不显示地点教师`() {
        assertEquals(
            TimetableBlockPresentation(2, TimetableBlockMetaMode.NONE),
            timetableBlockPresentation(columnWidthDp = 45f, heightDp = 60f, allowMeta = false),
        )
        assertEquals(
            TimetableBlockPresentation(1, TimetableBlockMetaMode.NONE),
            timetableBlockPresentation(columnWidthDp = 30f, heightDp = 60f, allowMeta = false),
        )
    }
}
