package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.feature.calendar.domain.model.CalendarDayCell
import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItem
import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItemKind
import java.time.Instant
import java.time.ZoneId

private const val MAX_VISIBLE_ITEMS = 4

/** 月视图单日格子：日期、农历与当天事项彩色标签（超过 4 条显示 +N）。 */
@Composable
fun MonthDayCell(
    cell: CalendarDayCell,
    isSelected: Boolean,
    onClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    lunarLabel: String? = null,
    isLunarFestival: Boolean = false,
    onItemClick: (CalendarMonthItem) -> Unit = {},
) {
    val dayOfMonth = remember(cell.date) {
        Instant.ofEpochMilli(cell.date).atZone(ZoneId.systemDefault()).dayOfMonth
    }
    val textColor = when {
        cell.isToday -> MaterialTheme.colorScheme.onPrimary
        !cell.isCurrentMonth -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(116.dp)
            .clickable { onClick(cell.date) }
            .padding(horizontal = 1.dp, vertical = 2.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .let {
                        if (cell.isToday) it.background(MaterialTheme.colorScheme.primary) else it
                    }
                    .let {
                        if (isSelected && !cell.isToday) {
                            it.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        } else it
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (cell.isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = textColor,
                )
            }
            if (lunarLabel != null) {
                Text(
                    text = lunarLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = when {
                        isLunarFestival -> MaterialTheme.colorScheme.tertiary
                        !cell.isCurrentMonth -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    },
                )
            }
        }
        Spacer(Modifier.height(2.dp))

        val visibleItems = cell.items.take(MAX_VISIBLE_ITEMS)
        val hiddenCount = cell.items.size - visibleItems.size
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            visibleItems.forEach { item ->
                MonthItemChip(item = item, onClick = { onItemClick(item) })
            }
            if (hiddenCount > 0) {
                Text(
                    text = "+$hiddenCount",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.sp,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun MonthItemChip(
    item: CalendarMonthItem,
    onClick: () -> Unit,
) {
    val baseColor = item.colorArgb?.let { Color(it.toInt()) } ?: when (item.kind) {
        CalendarMonthItemKind.EVENT -> MaterialTheme.colorScheme.primary
        CalendarMonthItemKind.TASK -> MaterialTheme.colorScheme.secondary
        CalendarMonthItemKind.COURSE -> MaterialTheme.colorScheme.tertiary
        CalendarMonthItemKind.HABIT -> MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(baseColor.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.kind == CalendarMonthItemKind.TASK || item.kind == CalendarMonthItemKind.HABIT) {
            Icon(
                imageVector = if (item.isCompleted) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.RadioButtonUnchecked
                },
                contentDescription = null,
                tint = if (item.isCompleted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(8.dp),
            )
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 8.sp,
            lineHeight = 9.sp,
            color = if (item.isCompleted) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            textDecoration = if (item.isCompleted) TextDecoration.LineThrough else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
