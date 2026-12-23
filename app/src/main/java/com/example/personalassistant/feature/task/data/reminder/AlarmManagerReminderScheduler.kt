package com.example.personalassistant.feature.task.data.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.personalassistant.core.utils.NotificationHelper
import com.example.personalassistant.feature.task.domain.reminder.REMINDER_REPEAT_INTERVAL_MILLIS
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.task.domain.model.MAX_TASK_REMINDERS
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 5 真实实现（AlarmManager 分支）。
 *
 * 调度策略：
 * - SDK ≥ S：能 scheduleExactAlarms 就用 setExactAndAllowWhileIdle，否则降级 set()
 * - SDK < S：直接 setExactAndAllowWhileIdle
 * - requestCode = taskId 低 31 位 + 偏移 50_000，避免与其他模块冲突
 * - data uri 用 task://{taskId} 让 Intent 不同则 PendingIntent 不复用（防止 FLAG_UPDATE_CURRENT 行为错乱）
 *
 * 适用场景：
 * - 短延迟（≤ 1 小时）且要求精确触发
 * - 复合调度器 [CompositeReminderScheduler] 在这里判定阈值
 */
@Singleton
class AlarmManagerReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
) : ReminderScheduler {

    override suspend fun schedule(info: ReminderInfo) {
        val triggerMillis = info.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (triggerMillis <= System.currentTimeMillis()) {
            Log.w(TAG, "triggerAt already past (${info.triggerAt}), skip scheduling for task=${info.taskId}")
            return
        }
        val pi = buildPendingIntent(
            info.taskId,
            info.title,
            info.body,
            info.persistent,
            info.slotIndex,
        ) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    Log.w(TAG, "fallback to inexact alarm (canScheduleExactAlarms=false) for task=${info.taskId}")
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
            Log.i(TAG, "🟦 [AlarmManager] scheduled task=${info.taskId} at=$triggerMillis")
        } catch (se: SecurityException) {
            Log.w(TAG, "setExactAndAllowWhileIdle rejected: ${se.message}")
        }
    }

    override suspend fun cancel(taskId: Long) {
        repeat(MAX_TASK_REMINDERS) { slot ->
            buildPendingIntent(taskId, "", "", slotIndex = slot, mutable = false)
                ?.let(alarmManager::cancel)
        }
        NotificationHelper.cancel(context, NotificationIdGenerator.forTask(taskId))
        Log.i(TAG, "🟦 [AlarmManager] cancelled task=$taskId")
    }

    override suspend fun cancelAll() {
        // AlarmManager 没有按 tag 取消的 API；这里靠调用方在重启时主动 cancelAll(taskIds)
        Log.i(TAG, "🟦 [AlarmManager] cancelAll is a no-op (use BootReceiver to cancel by id)")
    }

    private fun buildPendingIntent(
        taskId: Long,
        title: String,
        body: String,
        persistent: Boolean = false,
        slotIndex: Int = 0,
        mutable: Boolean = true,
    ): PendingIntent? {
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TASK_REMINDER
            putExtra(TaskReminderReceiver.EXTRA_TASK_ID, taskId)
            putExtra(TaskReminderReceiver.EXTRA_TITLE, title)
            putExtra(TaskReminderReceiver.EXTRA_BODY, body)
            putExtra(TaskReminderReceiver.EXTRA_PERSISTENT, persistent)
            putExtra(TaskReminderReceiver.EXTRA_SLOT_INDEX, slotIndex)
            data = reminderUri(taskId, slotIndex)
        }
        val requestCode = requestCodeFor(taskId, slotIndex)
        val flags = if (mutable) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    companion object {
        private const val TAG = "TaskReminderAlarm"
        private const val REQUEST_CODE_BASE = 50_000

        private fun reminderUri(taskId: Long, slotIndex: Int) = android.net.Uri.parse(
            if (slotIndex == 0) "task://$taskId" else "task://$taskId/reminders/$slotIndex",
        )

        private fun requestCodeFor(taskId: Long, slotIndex: Int): Int =
            if (slotIndex == 0) {
                REQUEST_CODE_BASE + (taskId and 0x7FFF_FFFFL).toInt()
            } else {
                REQUEST_CODE_BASE + 1_000 + ((taskId * MAX_TASK_REMINDERS + slotIndex) and 0x0FFF_FFFFL).toInt()
            }

        /** 持续提醒触发后由 Receiver 排下一次；取消 task 会清除同一个 PendingIntent。 */
        fun scheduleNextPersistent(
            context: Context,
            taskId: Long,
            slotIndex: Int,
            title: String,
            body: String,
        ) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, TaskReminderReceiver::class.java).apply {
                action = TaskReminderReceiver.ACTION_TASK_REMINDER
                putExtra(TaskReminderReceiver.EXTRA_TASK_ID, taskId)
                putExtra(TaskReminderReceiver.EXTRA_TITLE, title)
                putExtra(TaskReminderReceiver.EXTRA_BODY, body)
                putExtra(TaskReminderReceiver.EXTRA_PERSISTENT, true)
                putExtra(TaskReminderReceiver.EXTRA_SLOT_INDEX, slotIndex)
                data = reminderUri(taskId, slotIndex)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                requestCodeFor(taskId, slotIndex),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val triggerAt = System.currentTimeMillis() + REMINDER_REPEAT_INTERVAL_MILLIS
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            } catch (se: SecurityException) {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                Log.w(TAG, "persistent exact alarm rejected: ${se.message}")
            }
        }
    }
}
