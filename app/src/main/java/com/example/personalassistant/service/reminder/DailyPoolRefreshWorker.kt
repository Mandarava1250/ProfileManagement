package com.example.personalassistant.service.reminder

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.personalassistant.feature.finance.domain.usecase.RefreshDailyPoolUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

/**
 * Phase 7a：每日 00:01 触发刷新的 Worker
 *
 * 调度链路：
 * - Application.onCreate()：调度器注册"下一个 00:01"的 Worker
 * - BootReceiver.onReceive()：设备重启后重新调度
 * - Worker 自身跑完后：调用 [DailyPoolRefreshScheduler.scheduleNext] 续约下一天
 *
 * 入参：无（WorkManager 只用 unique name 区分）
 *
 * ## Phase 2.7：自续约为什么不再「自我取消」
 *
 * 以前续约用的是**固定** unique name + `ExistingWorkPolicy.REPLACE`，
 * 而 REPLACE 的语义是「取消已有的同名任务」——
 * **正在跑的这个 Worker 自己把自己 cancel 了**。
 *
 * 现在 unique name 按**目标执行日**区分（见 [DailyPoolRefreshScheduler.uniqueWorkNameFor]）：
 * 自续约排的是「明天」的名字，跟「今天」正在跑的这个不是同一个 → 不会互相取消。
 *
 * ## ⚠️ Phase 32：续约的目标日从「input data」里读
 *
 * 光靠「当前时区的今天 + 1」算续约目标日，在**改时区**之后会断链：
 * 被保留的旧任务名是「旧时区今天+1」，却在新时区的「今天」触发；
 * 续约时算出的目标日 == 它自己的名字 → `KEEP` 命中正在运行的自己 →
 * 续约请求被丢弃 → **零钱池刷新只再跑一次就再也不跑了**。
 *
 * 所以排任务时把**目标日**写进 input data（[DailyPoolRefreshScheduler.KEY_TARGET_EPOCH_DAY]），
 * 续约时用 [DailyPoolRefreshScheduler.scheduleRenewal] 按「自己的目标日 + 1」算 ——
 * 结构上不可能等于自己的目标日。
 */
@HiltWorker
class DailyPoolRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val refreshDailyPool: RefreshDailyPoolUseCase,
    private val scheduler: DailyPoolRefreshScheduler,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        Log.i(TAG, "🟢 [DailyPoolRefreshWorker] start at ${System.currentTimeMillis()}")
        refreshDailyPool(System.currentTimeMillis())
        // 自续约下一天（目标日 = 自己的目标日 + 1，不会命中自己 → 链不会断）
        val ownTarget = inputData
            .getLong(DailyPoolRefreshScheduler.KEY_TARGET_EPOCH_DAY, NO_TARGET_EPOCH_DAY)
            .takeIf { it != NO_TARGET_EPOCH_DAY }
            ?.let(LocalDate::ofEpochDay)
        val renewedFor = scheduler.scheduleRenewal(System.currentTimeMillis(), ownTarget)
        Log.i(TAG, "✅ [DailyPoolRefreshWorker] success, renewed for $renewedFor")
        Result.success()
    } catch (ce: CancellationException) {
        // ⚠️ 协程被取消（work 被 cancel / scope 被取消）→ **必须原样抛出**。
        //
        // `CancellationException` 是 `Exception` 的子类，会被下面那个 `catch (e: Exception)`
        // 吞掉并转成 `Result.retry()` —— 那是错的：work 已经被取消了，
        // 还让它 retry 会留下一条「永远重试」的僵尸记录。
        // 抛出去，交给协程框架按「已取消」处理。
        Log.w(TAG, "DailyPoolRefreshWorker cancelled")
        throw ce
    } catch (e: Exception) {
        Log.e(TAG, "DailyPoolRefreshWorker failed", e)
        Result.retry() // WorkManager 内置 exponential backoff
    }

    companion object {
        private const val TAG = "DailyPoolRefresh"

        /**
         * input data 里**没有**目标日时的哨兵值。
         *
         * 用 [Long.MIN_VALUE]（不可能是合法的 epochDay）而不是 0 ——
         * 0 是合法的日期（1970-01-01），拿它当哨兵会误判。
         */
        private const val NO_TARGET_EPOCH_DAY = Long.MIN_VALUE
    }
}
