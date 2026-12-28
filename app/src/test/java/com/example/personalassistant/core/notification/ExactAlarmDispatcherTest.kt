package com.example.personalassistant.core.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class ExactAlarmDispatcherTest {

    @Test
    fun android12WithoutPermissionUsesInexactAlarm() {
        val calls = mutableListOf<String>()

        val result = dispatchExactAlarm(
            sdkInt = ExactAlarmPermissionHelper.ANDROID_12_SDK_INT,
            operation = "reminder",
            canScheduleExact = { false },
            setExact = { calls += "exact:$it" },
            setInexact = { calls += "inexact:$it" },
        )

        assertEquals(ExactAlarmDispatchResult.INEXACT_NO_PERMISSION, result)
        assertEquals(listOf("inexact:reminder"), calls)
    }

    @Test
    fun exactAlarmRunsWhenPermissionIsAvailable() {
        val calls = mutableListOf<String>()

        val result = dispatchExactAlarm(
            sdkInt = ExactAlarmPermissionHelper.ANDROID_12_SDK_INT,
            operation = "reminder",
            canScheduleExact = { true },
            setExact = { calls += "exact:$it" },
            setInexact = { calls += "inexact:$it" },
        )

        assertEquals(ExactAlarmDispatchResult.EXACT, result)
        assertEquals(listOf("exact:reminder"), calls)
    }

    @Test
    fun revokedPermissionDuringDispatchFallsBackWithoutLosingReminder() {
        val calls = mutableListOf<String>()

        val result = dispatchExactAlarm(
            sdkInt = ExactAlarmPermissionHelper.ANDROID_12_SDK_INT,
            operation = "reminder",
            canScheduleExact = { true },
            setExact = {
                calls += "exact:$it"
                throw SecurityException("revoked")
            },
            setInexact = { calls += "inexact:$it" },
        )

        assertEquals(ExactAlarmDispatchResult.INEXACT_REJECTED, result)
        assertEquals(listOf("exact:reminder", "inexact:reminder"), calls)
    }

    @Test
    fun preAndroid12SkipsPermissionQuery() {
        var queried = false

        val result = dispatchExactAlarm(
            sdkInt = ExactAlarmPermissionHelper.ANDROID_12_SDK_INT - 1,
            operation = "reminder",
            canScheduleExact = {
                queried = true
                false
            },
            setExact = {},
            setInexact = {},
        )

        assertEquals(ExactAlarmDispatchResult.EXACT, result)
        assertEquals(false, queried)
    }
}
