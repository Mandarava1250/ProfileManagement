package com.example.personalassistant.service.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.personalassistant.core.holiday.di.HolidayReminderScheduler
import com.example.personalassistant.feature.settings.SettingsRepository
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.task.domain.usecase.RebuildTaskRemindersUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var reminderScheduler: ReminderScheduler
    @Inject lateinit var dailyPoolScheduler: DailyPoolRefreshScheduler
    @Inject lateinit var holidayReminderScheduler: HolidayReminderScheduler
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var rebuildTaskReminders: RebuildTaskRemindersUseCase
    @Inject lateinit var courseReminderRescheduler: CourseReminderRescheduler

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Log.i(TAG, "Device booted / app replaced, clearing stale reminders & rescheduling...")
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        reminderScheduler.cancelAll()
                        // Phase 22.7：扫全表重建任务提醒 —— 不再依赖用户打开 App
                        val rebuilt = rebuildTaskReminders()
                        Log.i(TAG, "Rebuilt $rebuilt task reminder(s) after boot")
                        // Phase 30：课程闹钟同样在重启后被系统清空了 —— 一并重排
                        courseReminderRescheduler.rescheduleAll()
                        dailyPoolScheduler.scheduleNext(System.currentTimeMillis())
                        // Phase 8 Sub-step 8：从 Settings 读取开关 + 时间，再重设节假日提前通知 Worker
                        val eveningEnabled = settingsRepository.holidayEveningReminderEnabled.first()
                        if (eveningEnabled) {
                            val hour = settingsRepository.holidayEveningHour.first()
                            val minute = settingsRepository.holidayEveningMinute.first()
                            holidayReminderScheduler.scheduleEveningReminder(hour, minute)
                        } else {
                            holidayReminderScheduler.cancelEveningReminder()
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "BootReceiver action failed: ${e.message}")
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
