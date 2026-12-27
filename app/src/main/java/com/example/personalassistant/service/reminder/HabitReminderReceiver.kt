package com.example.personalassistant.service.reminder

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.personalassistant.core.utils.NotificationHelper

/** 习惯闹钟触发后的通知。 */
class HabitReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HabitReminderScheduler.ACTION_HABIT_REMINDER) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val habitId = intent.getLongExtra(HabitReminderScheduler.EXTRA_HABIT_ID, -1L)
        val name = intent.getStringExtra(HabitReminderScheduler.EXTRA_HABIT_NAME).orEmpty()
        val minute = intent.getIntExtra(HabitReminderScheduler.EXTRA_MINUTE, 0)
        val encouragement = intent.getStringExtra(HabitReminderScheduler.EXTRA_ENCOURAGEMENT).orEmpty()
        if (habitId <= 0L || name.isBlank()) return

        NotificationHelper.showNotification(
            context = context,
            channelId = NotificationHelper.CHANNEL_HABIT,
            notificationId = HabitReminderScheduler.notificationId(habitId, minute),
            title = "习惯提醒：$name",
            content = encouragement.ifBlank { "到时间打卡啦" },
        )
    }
}
