package com.example.personalassistant.core.notification

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 32：[awaitPermissionResult] 的单测（纯 JVM）
 *
 * ## 守住的核心不变量
 *
 * **一次请求只能拿到「它自己那次」的结果。**
 *
 * 以前 Bridge 里的「暂存结果」没有时效：结果到了却没人等（协程被取消，
 * 或走了 `isGranted()` 提前返回）就会**永久滞留**；下一次请求 `register()`
 * 时无条件把它取走当成本次结果 → 立刻返回旧值 →
 * 若旧值是 `false`，UI 会把用户弹到系统设置页，
 * 而他其实刚在弹窗里点了「允许」。
 *
 * 现在靠**代次序号**堵住：每轮请求 `beginRequest()` 让上一轮的暂存结果失效。
 */
class AndroidNotificationPermissionRequesterTest {

    // ===== 基本流程 =====

    @Test
    fun `已经授权时直接返回 true`() = runTest {
        val bridge = ActivityResultBridge()
        assertTrue(awaitPermissionResult(bridge) { true })
    }

    @Test
    fun `未授权时等到本次的结果`() = runTest {
        val bridge = ActivityResultBridge()
        var result: Boolean? = null

        val job = launch { result = awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()

        bridge.set(true)
        advanceUntilIdle()
        job.join()

        assertEquals(true, result)
    }

    @Test
    fun `未授权时等到拒绝结果`() = runTest {
        val bridge = ActivityResultBridge()
        var result: Boolean? = null

        val job = launch { result = awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()

        bridge.set(false)
        advanceUntilIdle()
        job.join()

        assertEquals(false, result)
    }

    // ===== Phase 32：陈旧结果不能被下一轮消费 =====

    @Test
    fun `上一轮遗留的陈旧结果不会被本轮消费`() = runTest {
        // 复现 Bug 4 的现场：
        // 1. 上一轮的结果到了，但那时没人等 → 暂存在 Bridge 里（陈旧值 = false）
        // 2. 本轮请求 → 以前 register() 会**无条件**取走这个陈旧值 → 立刻返回 false
        //    → UI 把用户弹到系统设置页，而他其实刚点了「允许」
        val bridge = ActivityResultBridge()
        bridge.set(false) // 无人等待 → 暂存（陈旧值）

        var result: Boolean? = null
        val job = launch { result = awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()

        assertNull("上一轮的陈旧结果不该让本轮立刻返回", result)

        // 本轮真正的结果到了
        bridge.set(true)
        advanceUntilIdle()
        job.join()

        assertEquals(true, result)
    }

    @Test
    fun `已经授权的提前返回会清掉陈旧的暂存结果`() = runTest {
        val bridge = ActivityResultBridge()
        // 上一轮遗留的陈旧值
        bridge.set(false)

        // 本轮走 isGranted() 提前返回（这次请求不等结果）
        assertTrue(awaitPermissionResult(bridge) { true })

        // 陈旧值必须已被清掉 —— 否则下一次请求会拿到它
        var received: Boolean? = null
        bridge.register { received = it }
        assertNull("陈旧的暂存结果必须被清掉", received)
    }

    @Test
    fun `协程取消后到达的结果不会被下一轮消费`() = runTest {
        val bridge = ActivityResultBridge()

        // 第一轮：等结果，然后被取消
        val job = launch { awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()
        job.cancel()
        advanceUntilIdle()

        // 取消之后才到达的结果 → 没人等 → 暂存（陈旧值）
        bridge.set(false)

        // 下一轮：不能被这个陈旧值秒回
        var result: Boolean? = null
        val job2 = launch { result = awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()
        assertNull("取消后残留的结果不该让下一轮立刻返回", result)

        bridge.set(true)
        advanceUntilIdle()
        job2.join()

        assertEquals(true, result)
    }

    @Test
    fun `同时只有一个请求在等 时后来的自己收场`() = runTest {
        val bridge = ActivityResultBridge()
        var first: Boolean? = null
        var second: Boolean? = null

        val job1 = launch { first = awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()
        val job2 = launch { second = awaitPermissionResult(bridge) { false } }
        advanceUntilIdle()
        job2.join()

        // 第二个不能覆盖第一个的等待者 —— 它自己收场（false），不会永久挂起
        assertEquals(false, second)
        assertNull(first)

        bridge.set(true)
        advanceUntilIdle()
        job1.join()

        assertEquals(true, first)
    }
}
