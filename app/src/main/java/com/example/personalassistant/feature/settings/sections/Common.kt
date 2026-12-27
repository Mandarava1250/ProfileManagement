package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSectionTitle
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.ui.components.AppSwitch
import com.example.personalassistant.core.ui.components.SectionCaption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 13：设置页分组的公共 UI 部件
 *
 * 设置页改成按 课表 / 任务 / 记账 / 日历 / 我的 分组后，
 * 每个分组都用同一个 [ModuleHeader] 起头，视觉上把「谁的设置」讲清楚。
 */

/**
 * 模块标题条：图标 + 模块名（+ 一句说明）。
 *
 * 用 [MaterialTheme.typography.titleLarge] 而不是 titleMedium —— 它是分组的第一层标题，
 * 下面的卡片标题才是第二层，两级要拉得开。
 */
@Composable
fun ModuleHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    SectionCaption(title = title, modifier = modifier)
}

/** 设置页的开关属性行：灰图标 + 标题 + v3 规格开关 + 底部分隔线。 */
@Composable
fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                style = AppRowTitle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            AppSwitch(checked = checked, onCheckedChange = onCheckedChange)
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = LocalAppSurfaces.current.divider,
        )
    }
}

/** 设置页的危险操作行（红色图标 + 文字 + 尖角）。 */
@Composable
fun SettingDangerRow(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                style = AppRowTitle,
                color = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = LocalAppSurfaces.current.divider)
    }
}

/** 8dp 间隔（沿用设置页原有写法：给 Spacer 加 padding 来撑高度） */
@Composable
fun Spacer8() {
    androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(top = 8.dp))
}

/** 时间戳 → "yyyy-MM-dd HH:mm:ss" */
fun formatTimestamp(timestamp: Long): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    return formatter.format(Date(timestamp))
}
