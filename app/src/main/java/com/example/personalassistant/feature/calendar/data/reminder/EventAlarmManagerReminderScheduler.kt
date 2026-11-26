package com.example.personalassistant.feature.calendar.data.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 8 Sub-step 1：日历事件的 AlarmManager 调度器。
 *
 * 与任务端 [com.example.personalassistant.feature.task.data.reminder.AlarmManagerReminderScheduler]
 * 几乎一致，唯一区别是：
 * - REQUEST_CODE_BASE = 60_000（避免与任务段 50_000 撞 PendingIntent code）
 * - 触发接收器是 [EventReminderReceiver]，action 是 ACTION_EVENT_REMINDER
 * - data uri 用 event://{id} 让不同 intent 不复用同一个 PendingIntent
 *
 * 设计取舍：
 * - 沿用任务端的 [ReminderScheduler] 接口（Event 端通过 task 模块的接口注入）
 * - ReminderInfo.taskId 字段名虽叫 "taskId"，但实际是「主键 + 通知 ID 映射源」，
 *   这里传 eventId，类型为 Long，语义中立
 * - 不复用任务端的 WorkManager 分支：事件提醒由用户主动设置，频率低，
 *   直接走 AlarmManager 精确触发 + BootReceiver 开机重登
 *
 * ## Phase 31：data uri 带 occurrence 日期
 *
 * PendingIntent 的身份**只看 Intent**（不看 requestCode），所以同一个事件的
 * 多个 occurrence 如果共用一个 data uri，就会**互相顶掉** —— 用户只会收到
 * 最后一条提醒。所以重复事件的闹钟 data uri 形如 `event://{id}/2026-09-09`，
 * 每个 occurrence 一把「自己的钥匙」。
 *
 * 非重复事件仍然用 `event://{id}`（不带日期），这样「按事件 id 取消」的老路径照旧有效。
 */
@Singleton
class EventAlarmManagerReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
) : ReminderScheduler, EventOccurrenceReminderScheduler {

    override suspend fun schedule(info: ReminderInfo) {
        val triggerMillis = info.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (triggerMillis <= System.currentTimeMillis()) {
            Log.w(TAG, "triggerAt already past (${info.triggerAt}), skip scheduling for event=${info.taskId}")
            return
        }
        // 排闹钟路径用 `FLAG_UPDATE_CURRENT` —— 必定返回非空实例，
        // 但 `buildPendingIntent` 的返回类型已是可空（取消路径要判空），这里显式处理。
        val pi = buildPendingIntent(info.taskId, null, info.title, info.body) ?: return
        scheduleAlarm(pi, triggerMillis, info.taskId)
    }

    /**
     * Phase 31：给某个 occurrence 排闹钟（data uri 带 occurrence 日期）
     */
    override suspend fun scheduleOccurrence(info: ReminderInfo, occurrenceDate: LocalDate) {
        val triggerMillis = info.triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (triggerMillis <= System.currentTimeMillis()) {
            Log.w(
                TAG,
                "triggerAt already past (${info.triggerAt}), skip occurrence=$occurrenceDate event=${info.taskId}",
            )
            return
        }
        val pi = buildPendingIntent(info.taskId, occurrenceDate, info.title, info.body) ?: return
        scheduleAlarm(pi, triggerMillis, info.taskId)
    }

    override suspend fun cancel(eventId: Long) {
        // Phase 31：**判空**。
        //
        // `FLAG_NO_CREATE` + `PendingIntent.getBroadcast` 在没有已存在实例时返回 **null**
        // （SDK 签名 @Nullable）。以前这里声明成非空 → Kotlin 平台类型检查抛 NPE。
        //
        // 触发路径很常见：`CalendarViewModel.deleteEventFromEditor` 对**每个**被删事件都调 cancel，
        // 包括 `reminder == null` 的（那类事件根本没排过闹钟）→ 必然命中 null。
        val pi = buildPendingIntent(eventId, null, "", "", mutable = false)
        if (pi != null) {
            alarmManager.cancel(pi)
        }
        Log.i(TAG, "🟩 [EventAlarmManager] cancelled event=$eventId")
    }

    /**
     * Phase 31：取消某个事件在指定 occurrence 上的闹钟
     *
     * 重复事件的闹钟是**一把一把**排的（每个 occurrence 一把），
     * 所以取消时也得按 occurrence 逐把取消 —— 只取消 `event://{id}` 那把是不够的。
     */
    override suspend fun cancelOccurrences(eventId: Long, occurrenceDates: List<LocalDate>) {
        occurrenceDates.forEach { date ->
            val pi = buildPendingIntent(eventId, date, "", "", mutable = false)
            if (pi != null) {
                alarmManager.cancel(pi)
            }
        }
        if (occurrenceDates.isNotEmpty()) {
            Log.i(TAG, "🟩 [EventAlarmManager] cancelled event=$eventId occurrences=${occurrenceDates.size}")
        }
    }

    override suspend fun cancelAll() {
        // AlarmManager 没有按 tag 取消的 API；这里靠调用方在重启时主动 cancel(eventId)
        //
        // Phase 31：这段注释以前是**空承诺** —— 它说「靠 BootReceiver 重建」，
        // 但 BootReceiver 只重建任务提醒与课程闹钟，**没有重建事件提醒**。
        // 现在补上了：BootReceiver 会调
        // [com.example.personalassistant.feature.calendar.domain.usecase.RebuildEventRemindersUseCase]
        // 扫表重建事件提醒（开机 / 换时区时）。
        Log.i(TAG, "🟩 [EventAlarmManager] cancelAll is a no-op (use BootReceiver to cancel by id)")
    }

    /** 真正下闹钟（精确闹钟 + 权限兜底） */
    private fun scheduleAlarm(pi: PendingIntent, triggerMillis: Long, eventId: Long) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    Log.w(TAG, "fallback to inexact alarm (canScheduleExactAlarms=false) for event=$eventId")
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
            Log.i(TAG, "🟩 [EventAlarmManager] scheduled event=$eventId at=$triggerMillis")
        } catch (se: SecurityException) {
            Log.w(TAG, "setExactAndAllowWhileIdle rejected: ${se.message}")
        }
    }

    /**
     * Phase 31：返回类型改可空 —— `FLAG_NO_CREATE` 时可能没有已存在的实例。
     *
     * @param occurrenceDate 该 occurrence 的发生日；null = 非重复事件（不带日期的 data uri）
     * @param mutable true = `FLAG_UPDATE_CURRENT`（排闹钟，必定非空）；
     *                 false = `FLAG_NO_CREATE`（取消用，可能为 null）
     */
    private fun buildPendingIntent(
        eventId: Long,
        occurrenceDate: LocalDate?,
        title: String,
        body: String,
        mutable: Boolean = true,
    ): PendingIntent? {
        val intent = Intent(context, EventReminderReceiver::class.java).apply {
            action = EventReminderReceiver.ACTION_EVENT_REMINDER
            putExtra(EventReminderReceiver.EXTRA_EVENT_ID, eventId)
            putExtra(EventReminderReceiver.EXTRA_TITLE, title)
            putExtra(EventReminderReceiver.EXTRA_BODY, body)
            // ⚠️ data uri 决定 PendingIntent 的身份 —— occurrence 必须带日期，
            // 否则同一个事件的多个 occurrence 会互相顶掉（只剩最后一个闹钟）
            data = android.net.Uri.parse(
                if (occurrenceDate == null) "event://$eventId" else "event://$eventId/$occurrenceDate",
            )
        }
        val requestCode = REQUEST_CODE_BASE + (eventId and 0x7FFF_FFFFL).toInt()
        val flags = if (mutable) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    companion object {
        private const val TAG = "EventReminderAlarm"

        /**
         * PendingIntent request code 基址。
         *
         * 任务端使用 50_000；这里用 60_000 拉开段位，避免同 id 撞码。
         * （其实只要 taskId != eventId 就不撞，但分段更安全）。
         *
         * ⚠️ request code **不参与** PendingIntent 的身份判定 ——
         *    身份只看 Intent 本身，区分 occurrence 靠的是 data uri。
         */
        const val REQUEST_CODE_BASE = 60_000
    }
}
