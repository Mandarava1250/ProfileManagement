package com.example.personalassistant.core.notification

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.personalassistant.core.utils.NotificationHelper

/**
 * 任务、清单和课程提醒共用的通知出口。
 *
 * 权限判断与“没有权限不弹通知”的口径只保留在这里；各模块只负责把提醒
 * 触发时所需的内容和点击目标准备好，避免三套接收器分别维护权限判断。
 */
object ReminderNotificationDispatcher {

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun show(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        content: String,
        intent: Intent? = null,
    ): Boolean {
        if (!canPostNotifications(context)) return false
        NotificationHelper.showNotification(
            context = context,
            channelId = channelId,
            notificationId = notificationId,
            title = title,
            content = content,
            intent = intent,
        )
        return true
    }
}
