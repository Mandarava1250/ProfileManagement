package com.example.personalassistant.feature.settings.sections

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.personalassistant.core.notification.ActivityResultBridge
import com.example.personalassistant.core.notification.NotificationPermissionGateViewModel
import com.example.personalassistant.core.notification.NotificationPermissionHelper
import com.example.personalassistant.core.notification.NotificationPermissionState
import com.example.personalassistant.core.notification.rememberNotificationPermissionState
import kotlinx.coroutines.launch

/**
 * 设置页里的「通知权限」卡片。
 *
 * ## 为什么需要它
 *
 * 之前设置页**完全没有**通知权限入口：
 * - 用户在系统设置里把通知关掉 → App 里没有任何地方能看状态、也没有任何地方能跳回去；
 * - 系统永久拒绝（`shouldShowRationale == false`）→ 弹不出系统框，
 *   旧版 Gate 只在「拒绝的那一刻」静默跳一次应用详情页，之后彻底没有入口。
 *
 * 现在这张卡片提供：
 * - **当前状态**（已开启 / 未询问 / 已拒绝 / 已被系统禁止）；
 * - **「去开启」**按钮 → 跳**系统通知设置页**（`ACTION_APP_NOTIFICATION_SETTINGS`）；
 * - 状态是 [NotificationPermissionState.DENIED]（还能再问一次系统框）时，
 *   额外给一个 **「重新询问」**按钮 —— 它会重置「已询问过」标志
 *   （[com.example.personalassistant.core.notification.PermissionRepository.resetNotificationPermissionAsked]）
 *   再弹一次系统权限框。
 *
 * 放在「我的」分组里（[ProfileSection] 内部），而不是新增一个 LazyColumn item ——
 * 新增 item 会打乱设置页顶部分组导航栏（`SETTINGS_SECTION_TITLES`）与
 * `LazyColumn` item 下标的对应关系。
 */
@Composable
fun NotificationPermissionSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: NotificationPermissionGateViewModel = hiltViewModel()
    val requester = vm.requester
    val permissionRepository = vm.permissionRepository

    val state = rememberNotificationPermissionState(
        permissionRepository = permissionRepository,
        requester = requester,
    )

    val bridge = remember { ActivityResultBridge() }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> bridge.set(granted) }

    // 「重新询问」的结果回来后重新标记「已询问」，避免 Gate 反复弹
    var reasking by remember { mutableStateOf(false) }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                Spacer8()
                Text("通知权限", style = MaterialTheme.typography.titleMedium)
            }
            Spacer8()
            Text(
                text = notificationPermissionLabel(state),
                style = MaterialTheme.typography.bodySmall,
            )

            if (state != null && state != NotificationPermissionState.GRANTED) {
                Spacer8()
                OutlinedButton(
                    onClick = { NotificationPermissionHelper.openNotificationSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("去开启通知")
                }
            }

            // DENIED = 拒绝过但系统还允许再问一次 → 给一个主动重问的入口
            if (state == NotificationPermissionState.DENIED) {
                Spacer8()
                OutlinedButton(
                    onClick = {
                        reasking = true
                        scope.launch {
                            // 清掉「已询问过」标志 → Gate 下次启动会重新弹系统框
                            permissionRepository.resetNotificationPermissionAsked()
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            val granted = requester.request(bridge)
                            permissionRepository.setNotificationPermissionAsked(true)
                            reasking = false
                            if (!granted) {
                                // 仍然没给 —— 引导去系统设置页
                                NotificationPermissionHelper.openNotificationSettings(context)
                            }
                        }
                    },
                    enabled = !reasking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (reasking) "正在询问…" else "重新询问")
                }
            }
        }
    }
}

/** 状态 → 用户可读文案。 */
private fun notificationPermissionLabel(state: NotificationPermissionState?): String = when (state) {
    null -> "正在读取通知权限状态…"
    NotificationPermissionState.GRANTED ->
        "已开启 —— 任务、课程、日程的提醒会正常送达。"
    NotificationPermissionState.NOT_ASKED ->
        "尚未询问 —— 首次进入时会请求通知权限。"
    NotificationPermissionState.DENIED ->
        "已拒绝 —— 提醒将无法送达。可以重新询问，或到系统设置里开启。"
    NotificationPermissionState.PERMANENTLY_DENIED ->
        "已被系统禁止 —— 无法再弹出权限请求，请到系统设置里手动开启。"
}
