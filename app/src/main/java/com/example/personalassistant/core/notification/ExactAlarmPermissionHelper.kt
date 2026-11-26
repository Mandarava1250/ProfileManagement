package com.example.personalassistant.core.notification

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * 精确闹钟权限（`SCHEDULE_EXACT_ALARM`）的查询与授权入口。
 *
 * ## 为什么需要它
 *
 * 三个提醒调度器（课程 / 任务 / 日程）在 SDK 31+ 上都会先问
 * `AlarmManager.canScheduleExactAlarms()`：
 * - 有权限 → `setExactAndAllowWhileIdle`（**精确**，准点响）
 * - 没权限 → 降级成 `set()`（**非精确**，系统不保证准点）
 *
 * 降级不是「失败」—— 闹钟照样排得上、也会触发，只是**触发时刻不保证准**：
 * Doze 下可能被推迟几十分钟甚至几小时。
 *
 * 用户看到的现象是「上课提醒迟到了」，但 App 里**没有任何地方**告诉用户
 * 「这是因为精确闹钟权限没给」。本类补上那一半：
 * 给 UI 一个**能查状态、能跳授权页**的入口。
 *
 * 写法与兜底策略对齐 [NotificationPermissionHelper]（同一个包、同一套写法）。
 *
 * ## 放哪儿
 *
 * 跟通知权限放一起，因为它们是同一类东西：**「不授权 → 功能降级但不会崩」的系统权限**，
 * 而且都在「提醒送达」这条链路上。UI 侧的卡片在
 * `feature/settings/sections/ExactAlarmPermissionSection.kt`。
 */
object ExactAlarmPermissionHelper {

    private const val TAG = "ExactAlarmPermission"

    /**
     * Android 12（S）—— 精确闹钟权限从这一版开始需要用户授权。
     *
     * 跟 [NotificationPermissionState.ANDROID_13_SDK_INT] 同一套写法：
     * 写成常量而不是直接用 `Build.VERSION_CODES.S`，
     * 这样纯逻辑分支可以脱离 Android API 单测。
     */
    const val ANDROID_12_SDK_INT = 31

    /**
     * 当前是否**可以**排精确闹钟。
     *
     * - SDK < 31：没有这个权限概念 → 恒为 true
     * - SDK ≥ 31：看 `AlarmManager.canScheduleExactAlarms()`
     *
     * ⚠️ 用户可以在系统设置里随时撤销这个权限 → 所以必须**每次**问，不能缓存。
     */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < ANDROID_12_SDK_INT) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return canScheduleExact(Build.VERSION.SDK_INT, alarmManager.canScheduleExactAlarms())
    }

    /**
     * 判定逻辑的**纯函数**版本（便于 JVM 单测，不需要 Robolectric）。
     *
     * 拆出来是因为 [canScheduleExact] 要碰 `AlarmManager`（Android API），
     * 而分支判断本身只是「SDK 够不够新 + 系统给不给权限」——
     * 这两件事拆开之后，纯逻辑部分就能被单测覆盖。
     *
     * @param sdkInt `Build.VERSION.SDK_INT`
     * @param hasExactAlarmCapability 系统是否允许本应用排精确闹钟
     */
    fun canScheduleExact(sdkInt: Int, hasExactAlarmCapability: Boolean): Boolean =
        if (sdkInt < ANDROID_12_SDK_INT) true else hasExactAlarmCapability

    /**
     * 跳到系统的「精确闹钟」授权页。
     *
     * - SDK ≥ 31：`Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM`（带 `package:` uri）
     * - SDK < 31：没有这个授权页 → 直接去应用详情页
     * - 个别 ROM 没有这个 Activity → 捕获 [ActivityNotFoundException] 退回应用详情页
     */
    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= ANDROID_12_SDK_INT) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "ACTION_REQUEST_SCHEDULE_EXACT_ALARM 不可用，退回应用详情页：${e.message}")
            }
        }
        openAppDetailsSettings(context)
    }

    /** 退回应用详情页（最后的兜底，打不开就算了，不能因此崩 App）。 */
    private fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "打不开应用详情页：${it.message}") }
    }
}
