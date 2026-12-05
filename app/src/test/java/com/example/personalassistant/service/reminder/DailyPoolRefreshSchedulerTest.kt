package com.example.personalassistant.service.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Phase 2.7：[DailyPoolRefreshScheduler] 的调度名生成单测（纯 JVM）
 *
 * ## 守住的核心不变量
 *
 * **Worker 自续约时排的名字，绝不能等于自己正在跑的那个名字。**
 *
 * 以前 unique name 是固定常量 + `ExistingWorkPolicy.REPLACE`，
 * 于是 Worker 在 `doWork()` 里调 `scheduleNext()` 时，
 * `REPLACE` 把它**自己**取消了。现在 unique name 按**目标执行日**区分，
 * 这条不变量就变成了「目标日 = 调用日 + 1」——
 * 只要这个等式成立，自我取消在结构上就不可能发生。
 *
 * 另外还守住了「同一天重复调用算同一个任务」——
 * 这是 KEEP 策略能去重的前提。
 */
class DailyPoolRefreshSchedulerTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millisOf(date: LocalDate, hour: Int, minute: Int): Long =
        ZonedDateTime.of(date.atStartOfDay(), zone).plusHours(hour.toLong())
            .plusMinutes(minute.toLong()).toInstant().toEpochMilli()

    // ===== 名字格式 =====

    @Test
    fun `唯一工作名带前缀和目标日期`() {
        assertEquals(
            "daily-pool-refresh-2026-11-26",
            DailyPoolRefreshScheduler.uniqueWorkNameFor(LocalDate.of(2026, 11, 26)),
        )
    }

    @Test
    fun `唯一工作名以固定前缀开头`() {
        val name = DailyPoolRefreshScheduler.uniqueWorkNameFor(LocalDate.of(2026, 1, 5))
        assertTrue(
            "名字必须以 ${DailyPoolRefreshScheduler.UNIQUE_WORK_NAME_PREFIX} 开头，实际=$name",
            name.startsWith(DailyPoolRefreshScheduler.UNIQUE_WORK_NAME_PREFIX),
        )
    }

    @Test
    fun `不同目标日得到不同名字`() {
        assertNotEquals(
            DailyPoolRefreshScheduler.uniqueWorkNameFor(LocalDate.of(2026, 11, 26)),
            DailyPoolRefreshScheduler.uniqueWorkNameFor(LocalDate.of(2026, 11, 27)),
        )
    }

    @Test
    fun `同一目标日得到同一个名字（KEEP 去重的前提）`() {
        assertEquals(
            DailyPoolRefreshScheduler.uniqueWorkNameFor(LocalDate.of(2026, 11, 26)),
            DailyPoolRefreshScheduler.uniqueWorkNameFor(LocalDate.of(2026, 11, 26)),
        )
    }

    // ===== 目标日计算 =====

    @Test
    fun `目标日是调用日的次日`() {
        val now = millisOf(LocalDate.of(2026, 11, 26), 10, 30)
        assertEquals(
            LocalDate.of(2026, 11, 27),
            DailyPoolRefreshScheduler.targetDateFor(now, zone),
        )
    }

    @Test
    fun `跨月时目标日落到下个月`() {
        val now = millisOf(LocalDate.of(2026, 11, 30), 23, 59)
        assertEquals(
            LocalDate.of(2026, 12, 1),
            DailyPoolRefreshScheduler.targetDateFor(now, zone),
        )
    }

    @Test
    fun `跨年时目标日落到下一年`() {
        val now = millisOf(LocalDate.of(2026, 12, 31), 8, 0)
        assertEquals(
            LocalDate.of(2027, 1, 1),
            DailyPoolRefreshScheduler.targetDateFor(now, zone),
        )
    }

    @Test
    fun `刚过零点时目标日仍是次日（旧的「今日零点」分支是死代码）`() {
        // 旧实现里 `isBefore(LocalTime.MIDNIGHT)` 恒为 false，
        // 「今日 00:00」永远走不到 —— 目标日一直是次日。
        // 现在直接算次日零点，行为必须完全一致。
        val now = millisOf(LocalDate.of(2026, 11, 26), 0, 0)
        assertEquals(
            LocalDate.of(2026, 11, 27),
            DailyPoolRefreshScheduler.targetDateFor(now, zone),
        )
    }

    @Test
    fun `一天里任何时刻调用，目标日都一样`() {
        val day = LocalDate.of(2026, 11, 26)
        val targets = (0..23).map { hour ->
            DailyPoolRefreshScheduler.targetDateFor(millisOf(day, hour, 30), zone)
        }
        assertEquals(
            "同一天内不同时刻调用必须算出同一个目标日",
            1,
            targets.distinct().size,
        )
    }

    // ===== 自我取消的不变量 =====

    @Test
    fun `Worker 在 D 日自续约时排的名字不等于 D 日自己的名字`() {
        // Worker 在 D 日 00:01 跑完 → 调 scheduleNext(now = D 日 00:01)
        val workerRunsOn = LocalDate.of(2026, 11, 26)
        val now = millisOf(workerRunsOn, 0, 1)

        val selfName = DailyPoolRefreshScheduler.uniqueWorkNameFor(workerRunsOn)
        val renewedName = DailyPoolRefreshScheduler.uniqueWorkNameFor(
            DailyPoolRefreshScheduler.targetDateFor(now, zone),
        )

        assertNotEquals(
            "自续约的名字不能等于自己的名字，否则还是会被 REPLACE 取消",
            selfName,
            renewedName,
        )
    }

    @Test
    fun `连续自续约会一路推进到下一天，不会停在原地`() {
        var day = LocalDate.of(2026, 11, 26)
        val visited = mutableListOf(day)
        repeat(5) {
            day = DailyPoolRefreshScheduler.targetDateFor(millisOf(day, 0, 1), zone)
            visited += day
        }
        assertEquals(
            listOf(
                LocalDate.of(2026, 11, 26),
                LocalDate.of(2026, 11, 27),
                LocalDate.of(2026, 11, 28),
                LocalDate.of(2026, 11, 29),
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2026, 12, 1),
            ),
            visited,
        )
    }

    // ===== tag 保持不变 =====

    @Test
    fun `Work tag 保持不变（它是取消的依据）`() {
        assertEquals("finance-daily-pool", DailyPoolRefreshScheduler.WORK_TAG)
    }

    // ===== Phase 32：续约目标日的不变量 =====

    @Test
    fun `续约目标日是自己的目标日加一天（正常情况）`() {
        // Worker 在目标日 D 的 00:01 跑完 → 续约排 D+1
        val ownTarget = LocalDate.of(2026, 11, 27)
        val now = millisOf(ownTarget, 0, 1)

        assertEquals(
            LocalDate.of(2026, 11, 28),
            DailyPoolRefreshScheduler.renewalTargetFor(now, zone, ownTarget),
        )
    }

    @Test
    fun `续约目标日永远不等于自己的目标日`() {
        // 这条不变量是「KEEP 不会命中自己」的根据 —— 一旦被破坏，
        // 续约请求会被丢弃 → 零钱池刷新只再跑一次就再也不跑了。
        val ownTargets = listOf(
            LocalDate.of(2026, 11, 26),
            LocalDate.of(2026, 11, 27),
            LocalDate.of(2026, 12, 31),
            LocalDate.of(2027, 1, 1),
        )
        // 各种「触发时刻」：正常触发、提前触发、延后触发
        val offsets = listOf(-36, -12, 0, 1, 5, 12, 24, 36)

        for (ownTarget in ownTargets) {
            for (offsetHours in offsets) {
                val now = millisOf(ownTarget, 0, 1) + offsetHours * 3_600_000L
                val renewed = DailyPoolRefreshScheduler.renewalTargetFor(now, zone, ownTarget)
                assertNotEquals(
                    "续约目标日不能等于自己的目标日（own=$ownTarget, offset=${offsetHours}h）",
                    ownTarget,
                    renewed,
                )
            }
        }
    }

    @Test
    fun `改时区后在错误的日期触发时 续约目标日仍不等于自己的目标日`() {
        // 复现 Bug 2 的现场：
        // 1. 旧任务在 UTC+8 下排的，目标日 = 2026-11-27，触发时刻 = 2026-11-27 00:01 (UTC+8)
        //    = 2026-11-26 16:01 UTC
        // 2. 用户飞到 UTC+0 → 这个任务实际在**新时区的 11-26** 触发
        // 3. Worker 续约时若用「当前时区的今天 + 1」→ 算出来是 2026-11-27
        //    == 它自己的名字 → KEEP 命中正在运行的自己 → 续约被丢弃 → 链断
        val utc = ZoneId.of("UTC")
        val ownTarget = LocalDate.of(2026, 11, 27)
        // 触发时刻（UTC+8 的 11-27 00:01）
        val fireAt = millisOf(ownTarget, 0, 1)

        // 旧算法（只看当前时区的今天 + 1）会算出自己的目标日 —— 这就是断链的原因
        assertEquals(
            "复现前提：旧算法确实会算出自己的目标日",
            ownTarget,
            DailyPoolRefreshScheduler.targetDateFor(fireAt, utc),
        )

        // 新算法：用自己的目标日 + 1 → 不会命中自己
        val renewed = DailyPoolRefreshScheduler.renewalTargetFor(fireAt, utc, ownTarget)
        assertNotEquals(
            "续约目标日不能等于自己的目标日，否则 KEEP 会命中自己",
            ownTarget,
            renewed,
        )
        assertEquals(LocalDate.of(2026, 11, 28), renewed)
    }

    @Test
    fun `续约目标日不早于当前时区的明天`() {
        // 触发时刻往前跳很多（时区大幅前移）时，「自己的目标日 + 1」的 00:01
        // 可能已经过去了 → 取 max 之后目标日不会早于「当前时区的明天」。
        val ownTarget = LocalDate.of(2026, 11, 27)
        val now = millisOf(LocalDate.of(2026, 11, 20), 12, 0)

        val renewed = DailyPoolRefreshScheduler.renewalTargetFor(now, zone, ownTarget)
        assertTrue(
            "续约目标日 $renewed 不该早于当前时区的明天",
            !renewed.isBefore(DailyPoolRefreshScheduler.targetDateFor(now, zone)),
        )
    }

    @Test
    fun `没有自己的目标日时退回当前时区的今天加一`() {
        // 老版本排的任务没有 input data → currentTarget = null
        val now = millisOf(LocalDate.of(2026, 11, 26), 10, 30)

        assertEquals(
            LocalDate.of(2026, 11, 27),
            DailyPoolRefreshScheduler.renewalTargetFor(now, zone, null),
        )
    }

    @Test
    fun `连续续约会一路推进到下一天`() {
        // 有了 input data 之后，续约不再依赖「当前时区的今天」——
        // 哪怕中途换了时区，链条也照样一天一天往前走。
        val utc = ZoneId.of("UTC")
        var ownTarget = LocalDate.of(2026, 11, 27)
        val visited = mutableListOf(ownTarget)
        repeat(3) {
            val now = millisOf(ownTarget, 0, 1)
            ownTarget = DailyPoolRefreshScheduler.renewalTargetFor(now, utc, ownTarget)
            visited += ownTarget
        }
        assertEquals(
            listOf(
                LocalDate.of(2026, 11, 27),
                LocalDate.of(2026, 11, 28),
                LocalDate.of(2026, 11, 29),
                LocalDate.of(2026, 11, 30),
            ),
            visited,
        )
    }

    @Test
    fun `input data 的 key 保持稳定（Worker 与调度器要一致）`() {
        assertEquals("dailyPoolTargetEpochDay", DailyPoolRefreshScheduler.KEY_TARGET_EPOCH_DAY)
    }
}
