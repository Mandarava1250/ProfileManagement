package com.example.personalassistant.service.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.personalassistant.core.holiday.di.HolidayReminderScheduler
import com.example.personalassistant.feature.calendar.domain.usecase.RebuildEventRemindersUseCase
import com.example.personalassistant.feature.settings.SettingsRepository
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.task.domain.usecase.RebuildTaskRemindersUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 开机广播接收器：BOOT_COMPLETED / MY_PACKAGE_REPLACED 时触发
 *
 * Phase 5 行为：
 * - 清空旧任务提醒（cancelAll）
 * - 由 [com.example.personalassistant.feature.task.data.repository.TaskRepositoryImpl] 的观察流
 *   在应用首次进入 UI 时自动 reschedule，无需在此枚举任务（避免 BroadcastReceiver 内做重 IO）
 *
 * Phase 7a 增量：
 * - 调度下一日的 [DailyPoolRefreshWorker]（WorkManager 被国产 ROM 杀掉后，重启时需重设）
 *
 * Phase 8 Sub-step 7 增量：
 * - 重设 [HolidayReminderScheduler]（提前通知 Worker）
 *
 * Phase 8 Sub-step 8 增量：
 * - 读取 SettingsRepository 当前 hour/minute，传入 scheduler 让 Worker 按用户设置的时间触发
 * - 若 [com.example.personalassistant.feature.settings.SettingsRepository.holidayEveningReminderEnabled] == false 则不调度
 *
 * ## Phase 22.7：不再依赖「用户打开 App」来重建任务提醒
 *
 * 原来这里只 `cancelAll()`，把重建责任推给「App 进程活着时的观察流」。
 * 但 AlarmManager 的闹钟在重启后被系统清空了 —— **用户不打开 App，提醒就永远不响**。
 *
 * 现在改成：BootReceiver 启动后扫全表重建（[RebuildTaskRemindersUseCase]）。
 * ## Phase 30：开机也重建**课程**提醒
 *
 * 任务提醒从 Phase 22.7 起就在开机时扫表重建了，课程提醒却一直没有 ——
 * 结果就是**重启手机后课程闹钟全部消失**，用户不打开 App 就再也收不到上课提醒。
 * 现在跟任务提醒一样，开机即重排当前学期的课程闹钟。
 *
 * ## Phase 31：三处加固
 *
 * 1. **各项调度独立 try/catch**：以前全部共用一个 `try`，
 *    任何一项抛异常（如 [CourseReminderScheduler.cancelAll] 的 NPE）都会
 *    **跳过后面所有步骤** —— 课程闹钟失败 → 零钱池刷新与节假日提醒也不排了。
 *    现在每项独立捕获，一项失败不影响其余。
 * 2. **`scope` 改为局部**：以前是实例字段且永不 cancel —— BroadcastReceiver 实例
 *    被回收后协程仍在跑（泄漏）。现在在 `onReceive` 内建、`finally` 里 cancel。
 * 3. **补时区 / 时间变更重排**：`ACTION_TIMEZONE_CHANGED` / `ACTION_TIME_CHANGED`
 *    时闹钟的绝对时刻会偏移（闹钟是按 epoch 毫秒排的），需要重排。
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var reminderScheduler: ReminderScheduler
    @Inject lateinit var dailyPoolScheduler: DailyPoolRefreshScheduler
    @Inject lateinit var holidayReminderScheduler: HolidayReminderScheduler
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var rebuildTaskReminders: RebuildTaskRemindersUseCase
    @Inject lateinit var courseReminderRescheduler: CourseReminderRescheduler
    // Phase 31：事件提醒也要重建 —— 以前只有任务提醒与课程闹钟被重建，
    // 用户设的日历事件提醒重启后永远不响（且不打开 App 就排不回来）。
    @Inject lateinit var rebuildEventReminders: RebuildEventRemindersUseCase

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Log.i(TAG, "Device booted / app replaced, clearing stale reminders & rescheduling...")
                val pendingResult = goAsync()
                // Phase 31：scope 改成局部作用域 —— finally 里 cancel，避免 Receiver 实例
                // 被回收后协程还在跑。
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                scope.launch {
                    try {
                        // Phase 31：每项调度**独立** try/catch —— 一项失败不连坐其余。
                        // 以前共用一个 try，课程闹钟一抛异常，
                        // 零钱池刷新与节假日提醒就都不排了。
                        runStep("cancel old task reminders") {
                            reminderScheduler.cancelAll()
                        }
                        // Phase 22.7：扫全表重建任务提醒 —— 不再依赖用户打开 App
                        runStep("rebuild task reminders") {
                            val rebuilt = rebuildTaskReminders()
                            Log.i(TAG, "Rebuilt $rebuilt task reminder(s) after boot")
                        }
                        // Phase 30：课程闹钟同样在重启后被系统清空了 —— 一并重排
                        runStep("reschedule course reminders") {
                            courseReminderRescheduler.rescheduleAll()
                        }
                        // Phase 31：事件提醒同样在重启后被系统清空了 —— 一并重建
                        runStep("rebuild event reminders") {
                            val rebuilt = rebuildEventReminders()
                            Log.i(TAG, "Rebuilt $rebuilt event reminder(s) after boot")
                        }
                        runStep("schedule daily pool refresh") {
                            dailyPoolScheduler.scheduleNext(System.currentTimeMillis())
                        }
                        // Phase 8 Sub-step 8：从 Settings 读取开关 + 时间，再重设节假日提前通知 Worker
                        runStep("schedule holiday evening reminder") {
                            val eveningEnabled = settingsRepository.holidayEveningReminderEnabled.first()
                            if (eveningEnabled) {
                                val hour = settingsRepository.holidayEveningHour.first()
                                val minute = settingsRepository.holidayEveningMinute.first()
                                holidayReminderScheduler.scheduleEveningReminder(hour, minute)
                            } else {
                                holidayReminderScheduler.cancelEveningReminder()
                            }
                        }
                    } finally {
                        scope.cancel()
                        pendingResult.finish()
                    }
                }
            }
            // Phase 31：时区 / 系统时间变化 → 闹钟的绝对时刻会偏移，重排一次。
            // 课表提醒是按「本地时刻」换算成 epoch 毫秒排的，用户换时区后
            // 闹钟仍按旧时刻触发 → 整体偏移几小时。
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED -> {
                Log.i(TAG, "Timezone/time changed, rescheduling reminders...")
                val pendingResult = goAsync()
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                scope.launch {
                    try {
                        runStep("reschedule task reminders after time change") {
                            reminderScheduler.cancelAll()
                            val rebuilt = rebuildTaskReminders()
                            Log.i(TAG, "Rebuilt $rebuilt task reminder(s) after time change")
                        }
                        runStep("reschedule course reminders after time change") {
                            courseReminderRescheduler.rescheduleAll()
                        }
                        runStep("rebuild event reminders after time change") {
                            val rebuilt = rebuildEventReminders()
                            Log.i(TAG, "Rebuilt $rebuilt event reminder(s) after time change")
                        }
                        runStep("reschedule daily pool after time change") {
                            dailyPoolScheduler.scheduleNext(System.currentTimeMillis())
                        }
                    } finally {
                        scope.cancel()
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    /**
     * Phase 31：单步执行 + 独立错误捕获。
     *
     * 关键点：**不让一项失败连坐后面的步骤**。
     */
    private inline fun runStep(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "BootReceiver step '$name' failed: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
