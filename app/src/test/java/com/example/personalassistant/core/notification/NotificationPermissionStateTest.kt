package com.example.personalassistant.core.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 32：通知权限状态推导（[NotificationPermissionState.derive]）单测（纯 JVM）
 *
 * ## 为什么要单独测这一层
 *
 * 推导函数是**纯逻辑** —— `sdkInt` / `isGranted` / `alreadyAsked` /
 * `shouldShowRationale` 全部由调用方传入，不碰任何 Android API。
 * 所以这里不需要 Robolectric 就能覆盖全部分支。
 *
 * 守住的核心语义：
 * - 「没询问过」和「询问过但被永久拒绝」必须区分开 —— 之前只有一个布尔量，
 *   两者被混为一谈，导致永久拒绝后再无任何恢复入口。
 */
class NotificationPermissionStateTest {

    private val android13 = NotificationPermissionState.ANDROID_13_SDK_INT
    private val android12 = NotificationPermissionState.ANDROID_13_SDK_INT - 1

    // ===== SDK < 33 =====

    @Test
    fun `旧系统没有运行时通知权限，一律视为已授权`() {
        assertEquals(
            NotificationPermissionState.GRANTED,
            NotificationPermissionState.derive(
                sdkInt = android12,
                isGranted = false,
                alreadyAsked = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            NotificationPermissionState.GRANTED,
            NotificationPermissionState.derive(
                sdkInt = android12,
                isGranted = false,
                alreadyAsked = true,
                shouldShowRationale = true,
            ),
        )
    }

    // ===== 已授权 =====

    @Test
    fun `已授权时无论问没问过都是 GRANTED`() {
        assertEquals(
            NotificationPermissionState.GRANTED,
            NotificationPermissionState.derive(
                sdkInt = android13,
                isGranted = true,
                alreadyAsked = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            NotificationPermissionState.GRANTED,
            NotificationPermissionState.derive(
                sdkInt = android13,
                isGranted = true,
                alreadyAsked = true,
                shouldShowRationale = false,
            ),
        )
    }

    // ===== 没询问过 =====

    @Test
    fun `没询问过且未授权时是 NOT_ASKED`() {
        assertEquals(
            NotificationPermissionState.NOT_ASKED,
            NotificationPermissionState.derive(
                sdkInt = android13,
                isGranted = false,
                alreadyAsked = false,
                shouldShowRationale = false,
            ),
        )
    }

    @Test
    fun `没询问过时 rationale 的取值不影响结果`() {
        // 还没问过 → rationale 本来就没意义，两种取值都必须是 NOT_ASKED
        assertEquals(
            NotificationPermissionState.NOT_ASKED,
            NotificationPermissionState.derive(
                sdkInt = android13,
                isGranted = false,
                alreadyAsked = false,
                shouldShowRationale = true,
            ),
        )
    }

    // ===== 拒绝过 =====

    @Test
    fun `询问过且 rationale 为 true 时是 DENIED（还能再问一次）`() {
        assertEquals(
            NotificationPermissionState.DENIED,
            NotificationPermissionState.derive(
                sdkInt = android13,
                isGranted = false,
                alreadyAsked = true,
                shouldShowRationale = true,
            ),
        )
    }

    @Test
    fun `询问过且 rationale 为 false 时是 PERMANENTLY_DENIED（再也弹不出框）`() {
        assertEquals(
            NotificationPermissionState.PERMANENTLY_DENIED,
            NotificationPermissionState.derive(
                sdkInt = android13,
                isGranted = false,
                alreadyAsked = true,
                shouldShowRationale = false,
            ),
        )
    }

    // ===== 状态自带的两个判定 =====

    @Test
    fun `canRequestSystemDialog 只在 NOT_ASKED 和 DENIED 为 true`() {
        assertTrue(NotificationPermissionState.NOT_ASKED.canRequestSystemDialog)
        assertTrue(NotificationPermissionState.DENIED.canRequestSystemDialog)
        assertFalse(NotificationPermissionState.GRANTED.canRequestSystemDialog)
        assertFalse(NotificationPermissionState.PERMANENTLY_DENIED.canRequestSystemDialog)
    }

    @Test
    fun `needsSettingsPage 只在 PERMANENTLY_DENIED 为 true`() {
        assertTrue(NotificationPermissionState.PERMANENTLY_DENIED.needsSettingsPage)
        assertFalse(NotificationPermissionState.GRANTED.needsSettingsPage)
        assertFalse(NotificationPermissionState.NOT_ASKED.needsSettingsPage)
        assertFalse(NotificationPermissionState.DENIED.needsSettingsPage)
    }

    @Test
    fun `永久拒绝时不能再弹系统框，只能去设置页`() {
        val state = NotificationPermissionState.derive(
            sdkInt = android13,
            isGranted = false,
            alreadyAsked = true,
            shouldShowRationale = false,
        )
        assertFalse("永久拒绝不能再弹系统框", state.canRequestSystemDialog)
        assertTrue("永久拒绝只能去设置页", state.needsSettingsPage)
    }
}
