package com.example.personalassistant.feature.task.presentation.edit.components

import com.example.personalassistant.core.ui.components.clockTimeToLocalTime
import com.example.personalassistant.core.ui.components.localTimeToClockHour
import com.example.personalassistant.core.ui.components.clockZoneLabel

import java.time.LocalTime
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTimePickerTest {
    @Test
    fun `clock converts am pm including noon and midnight`() {
        assertEquals(LocalTime.of(0, 0), clockTimeToLocalTime(12, 0, false))
        assertEquals(LocalTime.of(12, 0), clockTimeToLocalTime(12, 0, true))
        assertEquals(LocalTime.of(1, 30), clockTimeToLocalTime(1, 30, false))
        assertEquals(LocalTime.of(13, 30), clockTimeToLocalTime(1, 30, true))
        assertEquals(12, localTimeToClockHour(LocalTime.MIDNIGHT))
        assertEquals(12, localTimeToClockHour(LocalTime.NOON))
    }

    @Test
    fun `cross timezone reminder stores an absolute instant`() {
        val picked = LocalDateTime.of(2026, 12, 21, 9, 30).atZone(ZoneId.of("Asia/Shanghai")).toInstant()
        assertEquals(
            LocalDateTime.of(2026, 12, 21, 1, 30),
            picked.atZone(ZoneId.of("UTC")).toLocalDateTime(),
        )
    }

    @Test
    fun `common timezone labels use Chinese names`() {
        assertEquals("中国标准时间", clockZoneLabel(ZoneId.of("Asia/Shanghai")).substringBefore(" ("))
        assertEquals("美国东部时间", clockZoneLabel(ZoneId.of("America/New_York")).substringBefore(" ("))
        assertEquals("协调世界时", clockZoneLabel(ZoneId.of("UTC")).substringBefore(" ("))
        assertEquals("格林尼治标准时间", clockZoneLabel(ZoneId.of("GMT")).substringBefore(" ("))
        assertEquals("UTC-8 时区", clockZoneLabel(ZoneId.of("Etc/GMT+8")).substringBefore(" ("))
        assertEquals("美国太平洋时间", clockZoneLabel(ZoneId.of("America/Los_Angeles")).substringBefore(" ("))
    }

    @Test
    fun `every available timezone has a Chinese primary name`() {
        val chinese = Regex("[\\u4e00-\\u9fff]")
        ZoneId.getAvailableZoneIds().forEach { id ->
            val primaryName = clockZoneLabel(ZoneId.of(id)).substringBefore(" (")
            assertTrue(id + " should have Chinese name, got " + primaryName, chinese.containsMatchIn(primaryName))
        }
    }
}
