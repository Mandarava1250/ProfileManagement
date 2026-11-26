package com.example.personalassistant.core.notification

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.first

/**
 * 通知权限的 Android 侧胶水层 + 供 UI 复用的状态订阅。
 *
 * 「状态怎么推导」在 [NotificationPermissionState.derive]（纯逻辑，可单测）；
 * 这里只负责把 Android 的实时信息喂给它。
 */
object NotificationPermissionHelper {

    private const val TAG = "NotificationPermission"

    /**
     * 打开**系统通知设置页**（[Settings.ACTION_APP_NOTIFICATION_SETTINGS]）。
     *
     * 之前 Gate 跳的是 [Settings.ACTION_APPLICATION_DETAILS_SETTINGS]（应用详情页），
     * 用户到了还要自己再点进「通知」才能找到开关 —— 现在直达通知设置页。
     *
     * 个别 ROM 没有 `ACTION_APP_NOTIFICATION_SETTINGS` 这个 Activity →
     * 捕获 [ActivityNotFoundException] 退回应用详情页。
     */
    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "ACTION_APP_NOTIFICATION_SETTINGS 不可用，退回应用详情页：${e.message}")
            openAppDetailsSettings(context)
        }
    }

    /** 退回应用详情页（最后的兜底，打不开就算了，不能因此崩 App）。 */
    private fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "打不开应用详情页：${it.message}") }
    }

    /** 当前是否已授权通知权限（SDK < 33 视为已授权）。 */
    fun isNotificationGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * 订阅「通知权限状态」。
 *
 * - 首次组合时读一次；
 * - 每次 Activity 回到前台（`ON_RESUME`）**重新读一次** ——
 *   这样用户在系统设置里把通知打开后，回到 App 横幅会自动消失，
 *   不用重启 App。
 *
 * @return null = 还在读（第一次异步读取尚未完成）
 */
@Composable
fun rememberNotificationPermissionState(
    permissionRepository: PermissionRepository,
    requester: NotificationPermissionRequester,
): NotificationPermissionState? {
    val context = LocalContext.current
    var state by remember { mutableStateOf<NotificationPermissionState?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(refreshTick) {
        val alreadyAsked = permissionRepository.notificationPermissionAsked.first()
        val granted = requester.isGranted()
        val rationale = context.currentShouldShowNotificationRationale()
        state = NotificationPermissionState.derive(
            sdkInt = Build.VERSION.SDK_INT,
            isGranted = granted,
            alreadyAsked = alreadyAsked,
            shouldShowRationale = rationale,
        )
    }
    return state
}

/**
 * 系统是否认为「还可以再问一次」——
 * `shouldShowRequestPermissionRationale == true` 表示用户明确拒绝过、
 * 但系统还允许再弹一次框。
 */
private fun Context.currentShouldShowNotificationRationale(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val activity = findActivity() ?: return false
    return ActivityCompat.shouldShowRequestPermissionRationale(
        activity,
        Manifest.permission.POST_NOTIFICATIONS,
    )
}

/** 从 ContextWrapper 链里找出 Activity（没有就 null）。 */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

/** 从 ContextWrapper 链里找出 LifecycleOwner（没有就 null）。 */
private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current != null) {
        if (current is LifecycleOwner) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
