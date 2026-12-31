package com.example.personalassistant.feature.timetable.presentation.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.example.personalassistant.core.utils.DateUtils
import java.time.LocalDate

/**
 * 周一到周日的日期头，高亮今天
 */
@Composable
fun DayHeaderRow(
    weekStart: LocalDate,
    today: LocalDate = LocalDate.now(),
    modifier: Modifier = Modifier,
    columnWidth: Dp? = null,
    lastColumnWidth: Dp? = null,
) {
    val labels = DateUtils.WEEKDAY_LABELS
    val rowModifier = if (columnWidth != null) {
        modifier.width(columnWidth * (labels.size - 1) + (lastColumnWidth ?: columnWidth))
    } else {
        modifier.fillMaxWidth()
    }
    Row(modifier = rowModifier) {
        labels.forEachIndexed { index, label ->
            val date = weekStart.plusDays(index.toLong())
            val isToday = date == today
            val resolvedColumnWidth = if (index == labels.lastIndex) {
                lastColumnWidth ?: columnWidth
            } else {
                columnWidth
            }
            Column(
                modifier = (if (resolvedColumnWidth != null) Modifier.width(resolvedColumnWidth) else Modifier.weight(1f))
                    .height(TIMETABLE_HEADER_HEIGHT)
                    .padding(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 今天：22dp 品牌蓝圆 + 白字
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${date.dayOfMonth}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = if (isToday) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
