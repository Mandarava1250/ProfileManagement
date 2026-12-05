package com.example.personalassistant.feature.settings.sections

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 32：[shouldUpgradeExactAlarms] 的单测（纯 JVM）
 *
 * ## 守住的核心不变量
 *
 * **只有「精确闹钟权限从 false 变成 true」这一种跳变，才允许把已排的闹钟重排一遍。**
 *
 * 为什么这条判定必须钉死：
 *
 * 精确闹钟权限是在**排闹钟的那一刻**问的 —— 没给权限时排的是 `set()`（非精确），
 * Doze 下可能推迟几十分钟。用户后来在系统设置里打开开关，**已经排好的闹钟仍然是非精确的**，
 * 提醒照样迟到 —— 卡片却写着「已开启 —— 提醒会准时送达」。
 *
 * 所以必须在检测到跳变时重排。但重排是**全量扫表**（课程 / 任务 / 日程三类），
 * 触发条件放宽一点就会变成「每次进设置页都重排一遍」——
 * 既没必要，也会让用户看到莫名其妙的「正在重排」。
 *
 * 反过来，判定放宽还有第二个后果：**漏判**（把该升的当成不用升），
 * 用户看到的还是「说修好了其实没修」。所以正反两个方向都要有断言。
 */
class ExactAlarmPermissionUpgradePolicyTest {

    // ===== 唯一该升级的组合 =====

    @Test
    fun `从未开启变成开启时要升级`() {
        assertTrue(
            "用户刚打开开关 → 必须重排，把非精确闹钟升级成精确的",
            shouldUpgradeExactAlarms(previous = false, current = true),
        )
    }

    // ===== 不该升级的组合 =====

    @Test
    fun `本来就是开启状态时不升级`() {
        assertFalse(
            "没有发生跳变 → 升级了也是白升级（还会白白扫一遍全表）",
            shouldUpgradeExactAlarms(previous = true, current = true),
        )
    }

    @Test
    fun `用户把开关关掉时不升级`() {
        assertFalse(
            "关掉之后更不可能排精确闹钟，不该触发重排",
            shouldUpgradeExactAlarms(previous = true, current = false),
        )
    }

    @Test
    fun `一直是未开启时不升级`() {
        assertFalse(
            "权限状态没变 → 不该重排",
            shouldUpgradeExactAlarms(previous = false, current = false),
        )
    }

    @Test
    fun `首次读到就是开启时不升级`() {
        // 首次读到的就是 true，说明用户在 App 关闭期间就开了开关 ——
        // 本次会话**没有观察到跳变**。这是已知缺口（要等下次开机才纠正），
        // 但至少不能在这里误判成「刚打开」→ 否则每次进设置页都重排一遍。
        assertFalse(
            "首次读到 true 不是跳变，不该触发重排",
            shouldUpgradeExactAlarms(previous = null, current = true),
        )
    }

    @Test
    fun `还在读状态时不升级`() {
        assertFalse(
            "还没读到状态 → 不该重排",
            shouldUpgradeExactAlarms(previous = null, current = false),
        )
    }

    @Test
    fun `两边都还没读到时不升级`() {
        assertFalse(
            "还没读到状态 → 不该重排",
            shouldUpgradeExactAlarms(previous = null, current = null),
        )
    }
}
