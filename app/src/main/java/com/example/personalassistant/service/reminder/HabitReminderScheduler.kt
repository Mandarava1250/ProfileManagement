package com.example.personalassistant.service.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.util.isScheduledOn
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/** 习惯按天/按周/间隔规则，在未来 8 天内排多时间点 Alarm。 */
class HabitReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
) {
    suspend fun rescheduleAll(habits: List<Habit>) {
        val today = LocalDate.now()
        val dates = (0..7).map { today.plusDays(it.toLong()) }
        cancelAll(habits, dates)
        for (habit in habits) {
            if (habit.isArchived || habit.reminders.isEmpty()) continue
            for (date in dates) {
                if (!habit.isScheduledOn(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())) {
                    continue
                }
                habit.reminders.take(MAX_SLOTS).forEachIndexed { slot, minute ->
                    val trigger = LocalDateTime.of(date, LocalTime.of(minute / 60, minute % 60))
                    if (trigger.isAfter(LocalDateTime.now())) {
                        schedule(habit, date, slot, minute, trigger)
                    }
                }
            }
        }
    }

    private fun cancelAll(habits: List<Habit>, dates: List<LocalDate>) {
        for (habit in habits) {
            for (date in dates) {
                for (slot in 0 until MAX_SLOTS) {
                    val pi = pendingIntent(habit.id, date, slot, false, "", 0, null)
                    if (pi != null) alarmManager.cancel(pi)
                }
            }
        }
    }

    /** 删除习惯后调用：此时它已不在数据库列表里，必须按 id 单独清掉未来闹钟。 */
    fun cancelForHabit(habitId: Long) {
        val today = LocalDate.now()
        for (offset in 0..7) {
            val date = today.plusDays(offset.toLong())
            for (slot in 0 until MAX_SLOTS) {
                pendingIntent(habitId, date, slot, false, "", 0, null)?.let(alarmManager::cancel)
            }
        }
    }

    private fun schedule(
        habit: Habit,
        date: LocalDate,
        slot: Int,
        minute: Int,
        trigger: LocalDateTime,
    ) {
        val pi = pendingIntent(
            habitId = habit.id,
            date = date,
            slot = slot,
            mutable = true,
            name = habit.name,
            minute = minute,
            encouragement = habit.encouragement,
        ) ?: return
        val millis = trigger.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.set(AlarmManager.RTC_WAKEUP, millis, pi)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, millis, pi)
        }
    }

    private fun pendingIntent(
        habitId: Long,
        date: LocalDate,
        slot: Int,
        mutable: Boolean,
        name: String,
        minute: Int,
        encouragement: String?,
    ): PendingIntent? {
        val intent = Intent(context, HabitReminderReceiver::class.java).apply {
            action = ACTION_HABIT_REMINDER
            putExtra(EXTRA_HABIT_ID, habitId)
            putExtra(EXTRA_HABIT_NAME, name)
            putExtra(EXTRA_MINUTE, minute)
            putExtra(EXTRA_ENCOURAGEMENT, encouragement)
            data = Uri.parse("personalassistant://habit-reminder/$habitId/${date.toEpochDay()}/$slot")
        }
        val flags = if (mutable) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(
            context,
            (habitId * 31 + date.dayOfYear * 11 + slot).toInt(),
            intent,
            flags,
        )
    }

    companion object {
        const val ACTION_HABIT_REMINDER = "com.example.personalassistant.action.HABIT_REMINDER"
        const val EXTRA_HABIT_ID = "habitId"
        const val EXTRA_HABIT_NAME = "habitName"
        const val EXTRA_MINUTE = "minute"
        const val EXTRA_ENCOURAGEMENT = "encouragement"
        private const val MAX_SLOTS = 8

        fun notificationId(habitId: Long, minute: Int): Int =
            200_000 + ((habitId % 4096).toInt() * 32 + (minute / 30).coerceIn(0, 47))
    }
}
