package com.example.personalassistant.core.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2.7：[ExactAlarmPermissionHelper] 的判定逻辑单测（纯 JVM）
 *
 * ## 为什么要单独测这一层
 *
 * 三个提醒调度器（课程 / 任务 / 日程）在没有精确闹钟权限时都会
 * **降级**成非精确闹钟 —— 闹钟照样响，但可能迟到几十分钟甚至几小时。
 *
 * 用户看到的现象是「提醒不准」，但 App 里以前**没有任何地方**告诉用户原因。
 * Phase 2.7 补了一张设置页卡片，那张卡片的状态就来自这里的判定。
 *
 * 判定逻辑抽成纯函数（`sdkInt` + `hasExactAlarmCapability` 都是入参），
 * 于是不需要 Robolectric 就能覆盖全部分支 ——
 * 跟 [NotificationPermissionState.derive] 同一套写法。
 */
class ExactAlarmPermissionHelperTest {

    private val android12 = ExactAlarmPermissionHelper.ANDROID_12_SDK_INT
    private val android11 = ExactAlarmPermissionHelper.ANDROID_12_SDK_INT - 1

    // ===== SDK < 31：没有这个权限概念 =====

    @Test
    fun `旧系统没有精确闹钟权限，一律视为可以`() {
        assertTrue(
            ExactAlarmPermissionHelper.canScheduleExact(
                sdkInt = android11,
                hasExactAlarmCapability = false,
            ),
        )
    }

    @Test
    fun `旧系统即使系统说不可以也照样视为可以`() {
        assertTrue(
            ExactAlarmPermissionHelper.canScheduleExact(
                sdkInt = android11,
                hasExactAlarmCapability = true,
            ),
        )
    }

    // ===== SDK >= 31：看系统给不给 =====

    @Test
    fun `新系统有权限时为可以`() {
        assertTrue(
            ExactAlarmPermissionHelper.canScheduleExact(
                sdkInt = android12,
                hasExactAlarmCapability = true,
            ),
        )
    }

    @Test
    fun `新系统没权限时为不可以`() {
        assertFalse(
            ExactAlarmPermissionHelper.canScheduleExact(
                sdkInt = android12,
                hasExactAlarmCapability = false,
            ),
        )
    }

    @Test
    fun `更高的版本同样只看系统给不给`() {
        assertFalse(
            ExactAlarmPermissionHelper.canScheduleExact(
                sdkInt = android12 + 5,
                hasExactAlarmCapability = false,
            ),
        )
    }
}
