package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.settings.HolidayPreferencesUi

/** 日历分组的长期设置（v3 属性行 + 开关行）。 */
@Composable
fun CalendarSection(
    holidayState: HolidayPreferencesUi,
    onAvoidEnabledChange: (Boolean) -> Unit,
    onEveningEnabledChange: (Boolean) -> Unit,
    onPickEveningTime: () -> Unit,
    onSyncHolidays: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ModuleHeader(icon = Icons.Rounded.CalendarMonth, title = "日历")
        SettingSwitchRow(
            icon = Icons.Rounded.CalendarMonth,
            title = "节假日避让",
            checked = holidayState.avoidEnabled,
            onCheckedChange = onAvoidEnabledChange,
        )
        SettingSwitchRow(
            icon = Icons.Rounded.NotificationsActive,
            title = "每日提前通知",
            checked = holidayState.eveningEnabled,
            onCheckedChange = onEveningEnabledChange,
        )
        if (holidayState.eveningEnabled) {
            GroupEntryRow(
                title = "提醒时间",
                value = holidayState.eveningTimeLabel,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp),
                    )
                },
                onClick = onPickEveningTime,
            )
        }
        GroupEntryRow(
            title = "节假日数据",
            value = holidayState.maxYear?.let { "$it 年及之前" } ?: "暂无数据",
            valueMuted = true,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onSyncHolidays,
        )
    }
}
