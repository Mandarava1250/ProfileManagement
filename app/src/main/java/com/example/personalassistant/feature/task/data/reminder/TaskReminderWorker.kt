package com.example.personalassistant.feature.task.data.reminder

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.personalassistant.core.utils.NotificationHelper
import com.example.personalassistant.core.notification.ReminderNotificationDispatcher
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import com.example.personalassistant.feature.task.domain.reminder.REMINDER_REPEAT_INTERVAL_MILLIS
import com.example.personalassistant.feature.task.domain.usecase.effectiveReminderRules
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Duration

/**
 * Phase 5 任务提醒 Worker —— WorkManager 触发时弹通知。
 *
 * 入参（来自 WorkManagerReminderScheduler.schedule）：
 * - KEY_TASK_ID: Long
 * - KEY_TITLE: String
 * - KEY_BODY: String
 * - KEY_TRIGGER_AT: String（Instant.toString()）
 *
 * Android 13+ 通知权限检查：WorkManager 进程默认没有 UI 上下文，
 * 所以这里只做 checkSelfPermission 检查；如未授权直接 Result.success() 退出，不弹通知。
 */
@HiltWorker
class TaskReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val taskRepository: TaskRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        val slotIndex = inputData.getInt(KEY_SLOT_INDEX, 0)
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val body = inputData.getString(KEY_BODY).orEmpty()
        if (taskId <= 0L || title.isBlank()) {
            Log.w(TAG, "invalid input, taskId=$taskId title='$title'")
            return Result.success()
        }
        val task = taskRepository.observeTaskById(taskId).first()
        if (task == null || task.isCompleted || task.effectiveReminderRules().getOrNull(slotIndex) == null) {
            Log.i(TAG, "skip task=$taskId (missing/completed/reminder cleared)")
            return Result.success()
        }
        val currentTitle = task.title
        val currentBody = task.description.orEmpty()
        return try {
            val notificationId = NotificationIdGenerator.forTask(taskId)
            ReminderNotificationDispatcher.show(
                context = applicationContext,
                channelId = NotificationHelper.CHANNEL_TASK,
                notificationId = notificationId,
                title = currentTitle,
                content = currentBody.ifBlank { "该任务到时间啦" },
            )
            if (inputData.getBoolean(KEY_PERSISTENT, false) && task.persistentReminder) {
                scheduleNextPersistent(taskId, slotIndex, currentTitle, currentBody)
            }
            Log.i(TAG, "🟦 [Worker] fired notification id=$notificationId task=$taskId title='$title'")
            Result.success()
        } catch (se: SecurityException) {
            // 通知权限被撤销
            Log.w(TAG, "Notification permission revoked: ${se.message}")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Worker failed for task=$taskId", e)
            Result.retry()
        }
    }

    private fun scheduleNextPersistent(taskId: Long, slotIndex: Int, title: String, body: String) {
        val next = OneTimeWorkRequestBuilder<TaskReminderWorker>()
            .setInitialDelay(Duration.ofMillis(REMINDER_REPEAT_INTERVAL_MILLIS))
            .setInputData(
                Data.Builder()
                    .putLong(KEY_TASK_ID, taskId)
                    .putString(KEY_TITLE, title)
                    .putString(KEY_BODY, body)
                    .putBoolean(KEY_PERSISTENT, true)
                    .putInt(KEY_SLOT_INDEX, slotIndex)
                    .build(),
            )
            .addTag(WorkManagerReminderScheduler.TAG)
            .addTag(WorkManagerReminderScheduler.taskTag(taskId))
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            WorkManagerReminderScheduler.uniqueName(taskId, slotIndex),
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            next,
        )
    }

    companion object {
        private const val TAG = "TaskReminderWorker"
        const val KEY_TASK_ID = "taskId"
        const val KEY_TITLE = "title"
        const val KEY_BODY = "body"
        const val KEY_TRIGGER_AT = "triggerAt"
        const val KEY_PERSISTENT = "persistent"
        const val KEY_SLOT_INDEX = "slotIndex"
    }
}
