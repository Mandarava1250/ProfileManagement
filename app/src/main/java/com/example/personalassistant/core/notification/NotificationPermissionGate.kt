package com.example.personalassistant.core.notification

import android.Manifest
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.coroutines.resume

/**
 * 通知权限引导 Composable —— Phase 8 末尾补完，Phase 32 重做。
 *
 * 使用方式（在 MainActivity 根节点包裹业务 UI）：
 * ```kotlin
 * NotificationPermissionGate {
 *     AppNavHost()
 * }
 * ```
 *
 * ## 行为（按 [NotificationPermissionState] 分支）
 *
 * | 状态 | 行为 |
 * |---|---|
 * | [NotificationPermissionState.GRANTED] | 什么都不做 |
 * | [NotificationPermissionState.NOT_ASKED] | 弹一次系统权限对话框 |
 * | [NotificationPermissionState.DENIED] | 展示引导横幅（「去开启」跳系统通知设置页），**不再自动弹窗** |
 * | [NotificationPermissionState.PERMANENTLY_DENIED] | 同上 —— 系统已禁止弹框，只能去设置页 |
 *
 * ## 相比旧版改了什么
 *
 * 1. **不再「启动时静默跳一次设置页」**。旧版只在用户拒绝的**那一刻**跳一次应用详情页，
 *    之后就再也没有入口了。现在改成常驻的**可见横幅** + 「去开启」按钮，
 *    而且跳的是**系统通知设置页**（`ACTION_APP_NOTIFICATION_SETTINGS`），不是应用详情页。
 * 2. **状态是显式的 4 态**（[NotificationPermissionState]），推导逻辑是纯函数、可单测。
 * 3. **横幅会在用户改完设置回来后自动消失** —— 每次 `ON_RESUME` 重新读一次权限状态。
 *
 * 注：不需要拦截 [content] 的渲染。Dialog 弹起时底层 UI 仍可见，符合 Android 规范。
 *
 * ★ 首帧顺序是硬约束（实测踩过）：[launcher] 必须在 [content] 的首帧提交之后再 launch。
 * 否则 GrantPermissionsActivity 会在首帧之前把本 Activity 切到 paused，
 * WindowManager 永远收不到 Displayed，用户看到的是一整张 Surface 白底（白屏），
 * 直到他点掉权限框为止。[awaitFirstDraw] 就是用来保证这个顺序的。
 */
@Composable
fun NotificationPermissionGate(
    requester: AndroidNotificationPermissionRequester = hiltViewModel<NotificationPermissionGateViewModel>().requester,
    permissionRepository: PermissionRepository = hiltViewModel<NotificationPermissionGateViewModel>().permissionRepository,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val bridge = remember { ActivityResultBridge() }

    val state = rememberNotificationPermissionState(
        permissionRepository = permissionRepository,
        requester = requester,
    )

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        bridge.set(granted)
    }

    // 一次性系统权限请求：**只有「从没问过」时才弹**。
    // 已经拒绝过的（DENIED / PERMANENTLY_DENIED）不再自动打扰用户 ——
    // 改由下面的横幅引导去系统设置页。
    var requested by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (requested) return@LaunchedEffect
        if (state != NotificationPermissionState.NOT_ASKED) return@LaunchedEffect
        requested = true
        // 先让业务 UI 出首帧，再触发系统弹窗（见类注释 ★）
        awaitFirstDraw(view)
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        val granted = withTimeoutOrNull(AWAIT_RESULT_TIMEOUT_MS) { requester.request(bridge) }
        if (granted == null) {
            // 没等到结果（回调丢失 / 进程被切走）：保持"未询问"，下次启动重试，
            // 也不跳系统设置页，避免把用户推到陌生界面。
            return@LaunchedEffect
        }
        // 无论结果如何，都标记"已询问"，避免重复弹窗打扰用户
        permissionRepository.setNotificationPermissionAsked(true)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (state == NotificationPermissionState.DENIED ||
            state == NotificationPermissionState.PERMANENTLY_DENIED
        ) {
            NotificationPermissionBanner(
                state = state,
                onOpenSettings = { NotificationPermissionHelper.openNotificationSettings(context) },
            )
        }
        content()
    }
}

/**
 * 通知权限的引导横幅（提示条 + 「去开启」按钮）。
 *
 * 只有在「已拒绝」或「被系统禁止」时才出现 —— 已授权的用户不该看到它。
 */
@Composable
private fun NotificationPermissionBanner(
    state: NotificationPermissionState,
    onOpenSettings: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("通知未开启", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (state == NotificationPermissionState.PERMANENTLY_DENIED) {
                        "系统已禁止本应用发送通知，请到系统设置里手动开启。"
                    } else {
                        "任务、课程、日程的提醒将无法送达，请到系统设置里开启。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onOpenSettings,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary,
                ),
            ) { Text("去开启") }
        }
    }
}

/**
 * 等首帧的兜底上限：静态界面可能不再触发第二次 onDraw，超时即视为已绘制。
 *
 * 取值依据：aosp_atd（GPU 关闭 + 软件渲染）上冷启动 Displayed 实测 +7.9s，
 * 400ms 极易误判超时并退化成「弹窗抢首帧」的白屏老路。给 2s 缓冲，
 * 正常设备 listener 会先触发、不受此值影响。
 */
private const val FIRST_DRAW_TIMEOUT_MS = 2000L

/** 等权限结果的兜底上限，避免协程无期限挂起。 */
private const val AWAIT_RESULT_TIMEOUT_MS = 120_000L

/**
 * 等 [view] 所在 Window 完成首帧绘制；最多等 [FIRST_DRAW_TIMEOUT_MS]。
 *
 * [LaunchedEffect] 的协程体在组合应用之后才派发，有可能已经错过首帧的 onDraw，
 * 因此这里必须带超时兜底：等不到就继续走，绝不能把权限请求永久卡死。
 */
private suspend fun awaitFirstDraw(
    view: View,
    timeoutMs: Long = FIRST_DRAW_TIMEOUT_MS,
) {
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val observer: ViewTreeObserver = view.viewTreeObserver
            val listener = object : ViewTreeObserver.OnDrawListener {
                override fun onDraw() {
                    // onDraw 回调内直接改监听器列表会抛异常，统一 post 出去摘除
                    view.post {
                        if (observer.isAlive) observer.removeOnDrawListener(this)
                    }
                    if (cont.isActive) cont.resume(Unit)
                }
            }
            observer.addOnDrawListener(listener)
            cont.invokeOnCancellation {
                view.post {
                    // 注意：这里必须显式传 [listener]。
                    // `invokeOnCancellation` 的 lambda receiver 是 CoroutineScope，
                    // 在里面写 `this` 拿到的是作用域而不是监听器 —— 类型对不上，编译就红。
                    if (observer.isAlive) observer.removeOnDrawListener(listener)
                }
            }
        }
    }
}

/**
 * 通知权限引导 ViewModel —— 用 @HiltViewModel 让 [NotificationPermissionGate] 直接拿依赖。
 *
 * 不放业务逻辑，只放依赖注入，gate 本身用 Composable 控制流程。
 */
@HiltViewModel
class NotificationPermissionGateViewModel @Inject constructor(
    val requester: AndroidNotificationPermissionRequester,
    val permissionRepository: PermissionRepository,
) : ViewModel()
