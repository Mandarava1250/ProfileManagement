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
        // 自续约下一天（排的是「明天」的名字，不会取消正在跑的「今天」这个）
        scheduler.scheduleNext(System.currentTimeMillis())
        Log.i(TAG, "✅ [DailyPoolRefreshWorker] success")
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
    }
}
