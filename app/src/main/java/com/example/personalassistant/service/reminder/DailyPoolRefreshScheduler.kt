package com.example.personalassistant.service.reminder

import android.content.Context
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 7a：每日零钱池刷新的 WorkManager 调度器
 *
 * ## 设计要点
 * - 用 OneTimeWorkRequest + initialDelay 算到下一个 00:01 的毫秒数
 * - uniqueName **按目标执行日区分**（`daily-pool-refresh-2026-11-26`）
 * - ExistingWorkPolicy.KEEP：同名任务已存在（未完成）就不重复入队
 * - Worker 跑完时由它自己调 [scheduleNext] 续约下一天（链式触发）
 * - 冷启动 / 设备重启也会调 [scheduleNext]（Application.onCreate / BootReceiver）
 *
 * ## ⚠️ Phase 2.7：为什么 uniqueName 不再是固定常量
 *
 * 以前是固定名 `"daily-pool-refresh"` + `ExistingWorkPolicy.REPLACE`。
 * 这个组合有个致命问题：**Worker 在自己执行途中把自己取消了**。
 *
 * 过程是这样的：
 * 1. Worker `daily-pool-refresh` 开始执行（`doWork()` 进入）
 * 2. `doWork()` 内部调 `scheduler.scheduleNext(...)` 自续约
 * 3. `scheduleNext` 用的是**同一个** unique name + `REPLACE`
 * 4. `REPLACE` 的语义是「取消已有的同名任务，再排新的」
 *    → **正在运行的那个 Worker 自己把自己 cancel 了**
 *
 * 后果：这次执行在 WorkManager 眼里是「已取消」而不是「成功」，
 * 而 cancel 发生在 Worker 自己的执行过程里 —— 不同 ROM / 不同 WorkManager 版本
 * 对「运行中被 REPLACE」的处理并不一致（有的直接停掉协程、有的只是标记），
 * 于是日志里出现莫名其妙的 CANCELLED，且零钱池刷新到底有没有跑完说不清。
 *
 * 改法：**唯一工作名带上目标执行日**。
 * - Worker 自续约的是「明天」的名字（`daily-pool-refresh-2026-11-27`），
 *   跟「今天」正在跑的那个（`daily-pool-refresh-2026-11-26`）**不是同一个名字**
 *   → 结构上不可能互相取消。
 * - 同一天重复调用 `scheduleNext()`（冷启动 + BootReceiver + 手动）算出的
 *   目标日相同 → 名字相同 → `KEEP` 策略下不会重复入队。
 *
 * ## 为什么策略是 KEEP 而不是 REPLACE
 *
 * KEEP 的语义是「已有**未完成**的同名任务就不动它」。
 * - Worker 自续约的是明天的名字，本来就不存在 → 正常入队 ✓
 * - 同一天重复 schedule → 名字相同 → 不重复入队 ✓
 * - REPLACE 每次调用都会把「已经排好的、还在延迟中的」任务换成一个新的
 *   → 每次都重算一遍 initialDelay，冷启动多次会不断推迟触发时刻；KEEP 不会。
 *
 * ## 为什么 cancelNext 改成按 tag 取消
 *
 * unique name 现在是按日期生成的，**没有固定名字可以 cancelUniqueWork**。
 * 而 tag 是稳定的（`finance-daily-pool`），所以改用
 * [WorkManager.cancelAllWorkByTag]。
 * 这个 tag 只被这一个调度器使用，所以「按 tag 全取消」
 * = 「取消所有已排的每日刷新」，语义与以前完全一致。
 */
@Singleton
class DailyPoolRefreshScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : DailyPoolRefresher {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    /**
     * 调度下一个 00:01 的刷新任务
     *
     * - 已存在同名任务（未完成）会被 **KEEP** 保留，不重复入队
     * - delay = (明日 00:01 - now) 毫秒数
     */
    override fun scheduleNext(now: Long) {
        val zone = ZoneId.systemDefault()
        val nowDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)

        // 目标 = 明天 00:01
        //
        // ⚠️ 以前这里还有一个 `isBefore(LocalTime.MIDNIGHT)` 的分支（「今日 00:00」）。
        // 那是**死代码**：`LocalTime` 的取值域从 `00:00:00` 起，
        // `isBefore(MIDNIGHT)` 恒为 false → 「今日 00:00」永远走不到，
        // 实际一直是「明日 00:00」。现在直接算明日零点，
        // **行为不变**，但不再留一段误导人的分支。
        val targetDate = targetDateFor(now, zone)
        val triggerAt = targetDate.atStartOfDay().plusMinutes(1)
        val delayMillis = Duration.between(nowDateTime, triggerAt).toMillis().coerceAtLeast(0L)

        Log.i(
            TAG,
            "scheduleNext: now=$nowDateTime, trigger=$triggerAt, delay=$delayMillis ms (${delayMillis / 1000}s)",
        )

        val request = OneTimeWorkRequestBuilder<DailyPoolRefreshWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .addTag(WORK_TAG)
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkNameFor(targetDate),
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * 取消已调度的任务（设置里关闭"每日零钱池刷新"等场景）
     *
     * ⚠️ 按 **tag** 取消，不是 `cancelUniqueWork` ——
     * unique name 现在按目标执行日生成，没有固定名字可 cancel。
     * [WORK_TAG] 只被这个调度器使用，按 tag 全取消 ≡ 取消所有已排的每日刷新。
     */
    override fun cancelNext() {
        workManager.cancelAllWorkByTag(WORK_TAG)
    }

    companion object {
        private const val TAG = "DailyPoolScheduler"

        /**
         * Work tag —— **取消的依据**。
         *
         * unique name 按日期生成（没有固定名字可 cancel），
         * 所以「取消所有已排的每日刷新」统一走
         * [WorkManager.cancelAllWorkByTag]。
         */
        const val WORK_TAG = "finance-daily-pool"

        /** unique name 的前缀（后面跟目标执行日） */
        const val UNIQUE_WORK_NAME_PREFIX = "daily-pool-refresh-"

        /**
         * 目标执行日 → unique work name。
         *
         * 每天一个名字（如 `daily-pool-refresh-2026-11-26`）：
         * - Worker 自续约的是「明天」的名字 → **不会**取消正在跑的「今天」那个
         * - 同一天重复调用 → 名字相同 → KEEP 策略下不重复入队
         *
         * @param targetDate 这次 work **要执行**的那一天（不是调用日）
         */
        fun uniqueWorkNameFor(targetDate: LocalDate): String =
            UNIQUE_WORK_NAME_PREFIX + targetDate

        /**
         * 一次 [scheduleNext] 排的工作**落在哪一天**。
         *
         * 规则：永远是「调用日的次日」—— 即次日 00:01 触发。
         *
         * 抽成纯函数（只依赖 `java.time`）是为了能写 JVM 单测：
         * 「Worker 在 D 日自续约 → 目标 D+1 ≠ D」这条不变量
         * 一旦被破坏，就会退回「自我取消」的老 bug。
         *
         * @param nowMillis 当前时间戳
         * @param zone 使用的时区（与调度器一致：系统默认时区）
         */
        fun targetDateFor(nowMillis: Long, zone: ZoneId): LocalDate =
            LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
                .toLocalDate()
                .plusDays(1)
    }
}
