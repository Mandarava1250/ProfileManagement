package com.example.personalassistant.feature.settings.sections

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.personalassistant.core.notification.ActivityResultBridge
import com.example.personalassistant.core.notification.NotificationPermissionGateViewModel
import com.example.personalassistant.core.notification.NotificationPermissionHelper
import com.example.personalassistant.core.notification.NotificationPermissionState
import com.example.personalassistant.core.notification.rememberNotificationPermissionState
import com.example.personalassistant.core.ui.components.GroupEntryRow
import kotlinx.coroutines.launch

/** 通知权限（v3 属性行）：状态放右侧，点行去系统通知设置；被拒绝时可重新询问。 */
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

    var reasking by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        GroupEntryRow(
            title = "通知权限",
            value = shortState(state),
            valueMuted = state != NotificationPermissionState.GRANTED,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = {
                if (state != null) {
                    NotificationPermissionHelper.openNotificationSettings(context)
                }
            },
        )
        if (state == NotificationPermissionState.DENIED) {
            GroupEntryRow(
                title = if (reasking) "正在询问…" else "重新询问通知权限",
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp),
                    )
                },
                onClick = {
                    if (!reasking) {
                        reasking = true
                        scope.launch {
                            permissionRepository.resetNotificationPermissionAsked()
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            val granted = requester.request(bridge)
                            permissionRepository.setNotificationPermissionAsked(true)
                            reasking = false
                            if (!granted) {
                                NotificationPermissionHelper.openNotificationSettings(context)
                            }
                        }
                    }
                },
            )
        }
    }
}

private fun shortState(state: NotificationPermissionState?): String = when (state) {
    null -> "读取中"
    NotificationPermissionState.GRANTED -> "已开启"
    NotificationPermissionState.NOT_ASKED -> "未询问"
    NotificationPermissionState.DENIED -> "已拒绝"
    NotificationPermissionState.PERMANENTLY_DENIED -> "系统已禁止"
}
