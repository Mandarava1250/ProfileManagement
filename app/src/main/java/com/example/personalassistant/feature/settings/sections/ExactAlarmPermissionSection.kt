package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.personalassistant.core.notification.ExactAlarmPermissionHelper
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.core.ui.components.rememberLifecycleResumeTick
import com.example.personalassistant.service.reminder.ExactAlarmUpgradeViewModel

/** 精确闹钟（v3 属性行）：状态放右侧，点行去系统设置；权限刚打开时自动升级已排闹钟。 */
@Composable
fun ExactAlarmPermissionSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val granted = rememberExactAlarmPermissionState()
    val upgradeViewModel: ExactAlarmUpgradeViewModel = hiltViewModel()
    val upgrading by upgradeViewModel.upgrading.collectAsState()

    var previousGranted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(granted) {
        val previous = previousGranted
        previousGranted = granted
        if (shouldUpgradeExactAlarms(previous, granted)) {
            upgradeViewModel.upgradeScheduledAlarms()
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        GroupEntryRow(
            title = "精确闹钟",
            value = when (granted) {
                null -> "读取中"
                true -> "已开启"
                false -> "未开启"
            },
            valueMuted = granted != true,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Alarm,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = {
                if (granted != null) {
                    ExactAlarmPermissionHelper.openExactAlarmSettings(context)
                }
            },
        )
        if (upgrading) {
            Text(
                text = "正在把已排的提醒升级为精确闹钟…",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun rememberExactAlarmPermissionState(): Boolean? {
    val context = LocalContext.current
    var granted by remember { mutableStateOf<Boolean?>(null) }
    val refreshTick = rememberLifecycleResumeTick()

    LaunchedEffect(refreshTick) {
        granted = ExactAlarmPermissionHelper.canScheduleExact(context)
    }
    return granted
}
