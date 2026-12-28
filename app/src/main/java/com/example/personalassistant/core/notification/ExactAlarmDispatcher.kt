package com.example.personalassistant.core.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.os.Build

/** 一次闹钟写入最终采用的精度。 */
internal enum class ExactAlarmDispatchResult {
    EXACT,
    INEXACT_NO_PERMISSION,
    INEXACT_REJECTED,
}

/**
 * Android 闹钟共用的精确调度入口。
 *
 * 任务、日程、课程、习惯的 AlarmManager 路径都遵循同一规则：系统允许时使用精确
 * 闹钟；没有授权时降级为非精确闹钟；授权在检查与写入之间被撤销时，也在
 * [SecurityException] 后降级，避免提醒彻底丢失。
 */
internal fun AlarmManager.scheduleExactOrFallback(
    triggerAtMillis: Long,
    operation: PendingIntent,
): ExactAlarmDispatchResult = dispatchExactAlarm(
    sdkInt = Build.VERSION.SDK_INT,
    operation = operation,
    canScheduleExact = ::canScheduleExactAlarms,
    setExact = { setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, it) },
    setInexact = { set(AlarmManager.RTC_WAKEUP, triggerAtMillis, it) },
)

/** 去掉 Android API 依赖的调度分支，供 JVM 单测直接验证。 */
internal fun <T> dispatchExactAlarm(
    sdkInt: Int,
    operation: T,
    canScheduleExact: () -> Boolean,
    setExact: (T) -> Unit,
    setInexact: (T) -> Unit,
): ExactAlarmDispatchResult {
    if (
        sdkInt >= ExactAlarmPermissionHelper.ANDROID_12_SDK_INT &&
        !canScheduleExact()
    ) {
        setInexact(operation)
        return ExactAlarmDispatchResult.INEXACT_NO_PERMISSION
    }

    return try {
        setExact(operation)
        ExactAlarmDispatchResult.EXACT
    } catch (_: SecurityException) {
        setInexact(operation)
        ExactAlarmDispatchResult.INEXACT_REJECTED
    }
}
