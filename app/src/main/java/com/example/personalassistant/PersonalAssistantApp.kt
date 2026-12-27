package com.example.personalassistant

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.personalassistant.core.backup.di.AttachmentCleanupScheduler
import com.example.personalassistant.core.holiday.data.HolidayPresetSyncer
import com.example.personalassistant.core.utils.CrashLogger
import com.example.personalassistant.core.utils.NotificationHelper
import com.example.personalassistant.feature.finance.domain.usecase.RefreshDailyPoolUseCase
import com.example.personalassistant.service.reminder.DailyPoolRefreshScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 应用入口
 *
 * - @HiltAndroidApp：Hilt 根节点，生成全局依赖图
 * - Configuration.Provider：让 WorkManager 使用 HiltWorkerFactory，让 Worker 也能注入
 *
 * Phase 7a 增量：
 * - onCreate 启动时同步触发一次零钱池刷新（兜底：Worker 错过或被国产 ROM 杀掉）
 * - 调度下一天的 WorkManager Worker
 */
@HiltAndroidApp
class PersonalAssistantApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var refreshDailyPool: RefreshDailyPoolUseCase
    @Inject lateinit var dailyPoolScheduler: DailyPoolRefreshScheduler

    // Phase 9 9b B1：启动时注册 24h 周期附件清理 Worker。
    // 接口在 core/backup/di/AttachmentCleanupModule.kt:67；实现 AttachmentCleanupSchedulerImpl
    // 用 Hilt @Provides @Singleton 装，本类只需声明 + 调一次 schedulePeriodic()。
    @Inject lateinit var attachmentCleanupScheduler: AttachmentCleanupScheduler

    /**
     * Phase 31：节假日预置数据的幂等同步。
     *
     * 修复前预置数据只在数据库**首次创建**时 seed 一次，
     * 已装用户升级后拿不到修正后的数据（比如 2026 春节块错位一天、少两天）。
     * 每次启动同步一次，保证库里的数据始终跟当前版本的预置数据一致。
     */
    @Inject lateinit var holidayPresetSyncer: HolidayPresetSyncer

    /**
     * 应用级 IO scope，用于 onCreate 的后台触发。
     * SupervisorJob 让单个协程失败不影响整个 App 启动。
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // ⚠️ 必须装在最前面：任何后续初始化抛的异常都要能被 capture 到。
        // 崩溃栈落到 filesDir/crash.log，一条 adb 命令就能捞出来（见 CrashLogger 的注释）。
        CrashLogger.install(this)
        createNotificationChannels()
        bootstrapFinance()
        syncHolidayPresets()

        // Phase 9 9b B1：调度附件清理周期任务（24h 周期，KEEP 策略）。
        // 同步调用：内部只构造 Constraints + PeriodicWorkRequest + enqueueUniquePeriodicWork，
        // 不阻塞 App 启动。失败不抛异常（WorkManager 会自己处理）。
        attachmentCleanupScheduler.schedulePeriodic()
        Log.i(TAG, "🧹 App.onCreate: scheduled attachment cleanup worker (24h periodic, KEEP)")
    }

    /**
     * Phase 7a：冷启动时刷新一次零钱池（如果当天还没创建）并注册 Worker 续约。
     */
    private fun bootstrapFinance() {
        appScope.launch {
            try {
                Log.i(TAG, "🟢 App.onCreate: refresh daily pool + schedule next worker")
                refreshDailyPool(System.currentTimeMillis())
                dailyPoolScheduler.scheduleNext(System.currentTimeMillis())
            } catch (e: Exception) {
                // 不阻断 App 启动；下次 Worker 触发或用户进 Finance tab 时再试
                Log.w(TAG, "bootstrapFinance failed: ${e.message}", e)
            }
        }
    }

    /**
     * Phase 31：同步节假日预置数据（幂等）。
     *
     * 放在 App 启动而不是 DatabaseCallback.onCreate ——
     * 后者只在数据库**首次创建**时触发，已装用户拿不到修正后的数据。
     */
    private fun syncHolidayPresets() {
        appScope.launch {
            try {
                val count = holidayPresetSyncer.sync()
                Log.i(TAG, "🗓️ App.onCreate: holiday presets synced ($count rows)")
            } catch (e: Exception) {
                // 不阻断 App 启动：节假日数据缺失只是「不避让」，比崩溃好得多
                Log.w(TAG, "syncHolidayPresets failed: ${e.message}", e)
            }
        }
    }

    /** WorkManager 配置由 Hilt 提供 WorkerFactory */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    /**
     * 注册所有通知渠道（Android 8.0+ 必需）
     * - 课程提醒
     * - 任务提醒
     * - 日程事件
     * - 零钱池刷新状态
     */
    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        listOf(
            NotificationChannel(
                NotificationHelper.CHANNEL_HABIT,
                "习惯提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "按习惯设置的提醒时间发送打卡通知"
            },
            NotificationChannel(
                NotificationHelper.CHANNEL_COURSE,
                "课程提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "上课前 N 分钟自动提醒"
                enableVibration(true)
            },
            NotificationChannel(
                NotificationHelper.CHANNEL_TASK,
                "任务提醒",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "任务截止前的提醒"
            },
            NotificationChannel(
                NotificationHelper.CHANNEL_EVENT,
                "日程提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "日历事件的提醒"
            },
            NotificationChannel(
                NotificationHelper.CHANNEL_FINANCE,
                "记账与零钱池",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "零钱池刷新、月度报表等"
            },
            // Phase 30 P7.1：备份失败提醒（默认重要度 —— 数据安全不容错过）
            NotificationChannel(
                NotificationHelper.CHANNEL_BACKUP,
                "备份提醒",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "自动备份失败等提醒"
            }
        ).forEach { nm.createNotificationChannel(it) }
    }

    companion object {
        private const val TAG = "PersonalAssistantApp"
    }
}
