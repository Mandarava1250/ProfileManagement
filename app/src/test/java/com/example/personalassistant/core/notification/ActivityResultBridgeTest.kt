package com.example.personalassistant.core.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2.7：[ActivityResultBridge] 的回调生命周期单测（纯 JVM）
 *
 * ## 为什么要单独测这一层
 *
 * Bridge 是「系统权限框的结果」与「业务层的 suspend 等待」之间**唯一**的桥。
 * 它之前有三个问题，全都是**静默**的（不崩、不报错，只是永远等不到结果）：
 *
 * 1. 回调**被覆盖**：同一 bridge 上第二个 `request()` 会把第一个的回调顶掉
 *    → 第一个协程永久挂起
 * 2. 回调**不清理**：协程取消后，回调仍然挂在 bridge 上
 *    → 之后任何一次 `set()` 都会去 resume 一个失效的协程
 * 3. 「先 invoke 再置 null」**不是原子的**
 *    → 并发投递时可能重复交付，或把新注册的回调误清掉
 *
 * 这类问题 Compose 层测不出来（没有 Robolectric，也测不到「挂起」这种状态），
 * 但纯 JVM 就能把每条分支钉死。
 */
class ActivityResultBridgeTest {

    // ===== 基本投递 =====

    @Test
    fun `注册后投递结果，回调收到该结果`() {
        val bridge = ActivityResultBridge()
        var received: Boolean? = null

        assertTrue(bridge.register { received = it })
        bridge.set(true)

        assertEquals(true, received)
    }

    @Test
    fun `投递后回调被清掉，不会重复交付`() {
        val bridge = ActivityResultBridge()
        var count = 0

        bridge.register { count++ }
        bridge.set(true)
        bridge.set(true)

        // 第二次 set() 时已经没有等待者了 → 结果被暂存，不会重复 invoke
        assertEquals(1, count)
    }

    @Test
    fun `投递 false 也照样交付`() {
        val bridge = ActivityResultBridge()
        var received: Boolean? = null

        bridge.register { received = it }
        bridge.set(false)

        assertEquals(false, received)
    }

    // ===== 不覆盖已有等待者 =====

    @Test
    fun `第二个注册者不会覆盖第一个，第一个仍然能拿到结果`() {
        val bridge = ActivityResultBridge()
        var first: Boolean? = null
        var second: Boolean? = null

        assertTrue(bridge.register { first = it })
        // 第二次注册失败 —— 这是关键：以前这里是直接赋值，第一个回调被顶掉
        assertFalse(bridge.register { second = it })

        bridge.set(true)

        assertEquals(true, first)
        assertNull("第二个注册者不应该拿到结果", second)
    }

    @Test
    fun `被占用时新注册者可以自己收场，不会永久挂起`() {
        val bridge = ActivityResultBridge()
        var second: Boolean? = null

        bridge.register { }
        val accepted = bridge.register { second = it }

        assertFalse(accepted)
        assertNull(second)
    }

    // ===== 结果早到（launch 先于 register）=====

    @Test
    fun `结果先到时会被暂存，注册时补交付`() {
        val bridge = ActivityResultBridge()

        // UI 侧是「先 launch、后 register」—— 结果完全可能先到
        bridge.set(true)

        var received: Boolean? = null
        assertTrue(bridge.register { received = it })

        assertEquals("早到的结果必须在注册时补交付", true, received)
    }

    @Test
    fun `早到的结果只被消费一次`() {
        val bridge = ActivityResultBridge()
        bridge.set(true)

        var first: Boolean? = null
        var second: Boolean? = null
        bridge.register { first = it }
        bridge.register { second = it }

        assertEquals(true, first)
        assertNull("暂存的结果不能被第二个注册者再拿走", second)
    }

    // ===== 清理 =====

    @Test
    fun `clearIfSame 只清掉自己那一个`() {
        val bridge = ActivityResultBridge()
        var mine: Boolean? = null
        var theirs: Boolean? = null

        bridge.register { mine = it }
        val other: (Boolean) -> Unit = { theirs = it }
        bridge.register(other) // 失败（槽已被占），但 other 仍是合法的「自己的」回调实例

        // 清一个**不是**当前槽里那个的回调 → 不应该动到当前的
        bridge.clearIfSame(other)
        bridge.set(true)

        assertEquals("别人的 clearIfSame 不该影响当前等待者", true, mine)
    }

    @Test
    fun `clearIfSame 清掉之后不再交付`() {
        val bridge = ActivityResultBridge()
        var received: Boolean? = null
        val callback: (Boolean) -> Unit = { received = it }

        bridge.register(callback)
        bridge.clearIfSame(callback)
        bridge.set(true)

        assertNull("回调被清掉后不应该再收到结果", received)
    }

    @Test
    fun `clear 清掉等待者与暂存结果`() {
        val bridge = ActivityResultBridge()
        var received: Boolean? = null

        bridge.register { received = it }
        bridge.clear()
        bridge.set(true)

        assertNull(received)
    }

    @Test
    fun `clear 之后暂存的结果也不再补交付`() {
        val bridge = ActivityResultBridge()
        bridge.set(true)
        bridge.clear()

        var received: Boolean? = null
        bridge.register { received = it }

        assertNull(received)
    }
}
