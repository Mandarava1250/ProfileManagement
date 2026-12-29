package com.example.personalassistant.feature.finance.presentation.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class FinanceDateUtilsTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    @Test
    fun `local date converts to and from DatePicker UTC midnight`() {
        val localNoon = LocalDate.of(2026, 12, 20)
            .atTime(15, 45)
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()

        val pickerMillis = FinanceDateUtils.toDatePickerMillis(localNoon, shanghai)
        assertEquals(
            LocalDate.of(2026, 12, 20).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            pickerMillis,
        )

        val localStart = FinanceDateUtils.fromDatePickerMillis(pickerMillis, shanghai)
        assertEquals(
            LocalDate.of(2026, 12, 20).atStartOfDay(shanghai).toInstant().toEpochMilli(),
            localStart,
        )
    }
}
