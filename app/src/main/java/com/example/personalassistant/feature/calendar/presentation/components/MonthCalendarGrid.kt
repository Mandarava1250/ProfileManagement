package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.personalassistant.feature.calendar.domain.model.CalendarDayCell
import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItem
import com.example.personalassistant.feature.calendar.presentation.CalendarUiState

/** 顶部周标题（周一 ~ 周日）—— 固定内容，提成文件级常量，别每次重组都新建 List */
private val WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * Phase 7c：月视图网格（6×7）
 *
 * 涟宝解读：
 * - 顶部 7 个 weekday 标题（一/二/.../日）
 * - LazyVerticalGrid 6 行 × 7 列 = 42 个 cell
 * - selectedDate 高亮 + click 通过 onDateClick 回调上抛
 *
 * Phase 8 Sub-step 9 Step 5：每个 cell 携带农历角标
 * - [lunarLabels] 的 key = [CalendarDayCell.date]（当天 00:00 millis）
 * - 找不到时不渲染（兼容旧 caller / 测试）
 */
@Composable
fun MonthCalendarGrid(
    cells: List<CalendarDayCell>,
    selectedDate: Long?,
    onDateClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    lunarLabels: Map<Long, CalendarUiState.LunarCellLabel> = emptyMap(),
    onItemClick: (date: Long, item: CalendarMonthItem) -> Unit = { _, _ -> },
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        // 顶部周标题
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            WEEKDAYS.forEach { day ->
                Text(
                    text = day,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        // 固定 42 格用普通 Column 排版，让月格和下方选中日议程共用外层滚动容器。
        // 月视图不再让网格自己吃掉剩余高度，避免议程被压在屏幕底部只剩一小条。
        Column(modifier = Modifier.fillMaxWidth()) {
            cells.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { cell ->
                        val label = lunarLabels[cell.date]
                        MonthDayCell(
                            cell = cell,
                            isSelected = cell.date == selectedDate,
                            onClick = onDateClick,
                            lunarLabel = label?.text,
                            isLunarFestival = label?.isFestival == true,
                            onItemClick = { item -> onItemClick(cell.date, item) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(7 - week.size) {
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
