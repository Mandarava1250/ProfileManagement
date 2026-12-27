package com.example.personalassistant.feature.habit.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.components.RingCheckbox
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType
import com.example.personalassistant.feature.habit.domain.model.HabitTodayItem

/** v3 习惯行：圆环 + 15sp 标题 + 12sp 元信息 + 右侧文字按钮 + 细分隔线。 */
@Composable
fun HabitRow(
    item: HabitTodayItem,
    onClick: () -> Unit,
    onEdit: () -> Unit = {},
    onCheckIn: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val habit = item.habit

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            RingCheckbox(
                checked = item.isMet,
                onCheckedChange = { checked ->
                    if (checked) onCheckIn() else onUndo()
                },
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = habit.name,
                    style = AppRowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "今日 ${item.count} / ${habit.targetCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                    )
                    Text(
                        text = habit.goalText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                    )
                    habit.groupName?.takeIf { it.isNotBlank() }?.let { group ->
                        Text(
                            text = group,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "编辑",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .clickable(onClick = onEdit)
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                )
                if (item.count > 0 && !item.isMet) {
                    Text(
                        text = "撤销",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .clickable(onClick = onUndo)
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    )
                }
                if (item.isMet) {
                    Text(
                        text = "已完成",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                } else {
                    Text(
                        text = "打卡",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable(onClick = onCheckIn)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = LocalAppSurfaces.current.divider)
    }
}

private val Habit.goalText: String
    get() {
        val unit = this.unit?.takeIf { it.isNotBlank() } ?: "次"
        return when (targetType) {
            HabitTargetType.DAILY -> "每日 $targetCount $unit"
            HabitTargetType.WEEKLY -> "每周 $targetCount $unit"
            HabitTargetType.INTERVAL -> "每 $intervalDays 天 $targetCount $unit"
        }
    }

/** 清单抽屉里的习惯入口（兼容旧调用）。 */
@Composable
fun HabitDrawerEntry(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "习惯",
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.sm, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(AppSpacing.sm))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
