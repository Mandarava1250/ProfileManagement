package com.example.personalassistant.feature.calendar.presentation.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.util.CalendarTaskFilter
import com.example.personalassistant.feature.calendar.domain.util.CalendarTimeRange
import com.example.personalassistant.feature.calendar.domain.util.sessionsOn
import com.example.personalassistant.feature.calendar.presentation.WeekDayColumn
import com.example.personalassistant.feature.calendar.presentation.WeekTimeline
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.presentation.util.rememberTaskCategoryColors
import java.time.Instant
import java.time.ZoneId

/** 左边时间刻度列的宽度 —— 全天标签区也要留出这么多，两边才对得齐 */
private val GutterWidth = 42.dp

/** 一小时占多高 */
private val HourHeight = 46.dp

/**
 * 周视图 = 整周 7 列并排的时间轴
 *
 * 伙伴给的草案（Demo_Week.html）长这样，从上到下：
 *
 * 1. **星期头部**：周一~周日横排，上面是「一二三四五六日」，下面是日期圆圈，选中的那天是实心色圆
 * 2. **全天标签区**：没有时刻的任务和全天日程，**按天分列**，位置跟下面的时间轴一一对齐
 * 3. **时间轴网格**：左边一列时间刻度，右边 7 列（周一~周日）并排，每列放各自的课程、事件和任务
 *    ——「现在」是一条红线，画在今天那一列上，左边带个小圆点
 *
 * 一条铁律：**每一件东西都待在自己那一天的列里**。
 * 任务堆在一个不分日期的地方，用户就分不清它是周几的（Phase 14 修的就是这个）。
 */
@Composable
fun WeekCalendarView(
    timeline: WeekTimeline,
    selectedDate: Long?,
    onDateClick: (Long) -> Unit,
    onToggleTask: (Task, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    /**
     * 时间轴的滚动条。
     *
     * 传 null = 时间轴自己滚（周视图独占一屏时用）；
     * 传外层的 = 时间轴跟着整页一起滚 —— 周视图要跟下面的「整周清单」
     * 共用一个滚动条时用，不然两个滚动区叠在一起，滚轮打架。
     */
    timeGridScrollState: ScrollState? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        // Phase 15 P1-2.2：三段之间留白 —— 星期头 / 全天标签区 / 时间轴
        // 挤在一起时看不出哪里是哪里
        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
        // ===== 1. 星期头部 =====
        WeekDayHeader(
            days = timeline.days,
            selectedDate = selectedDate,
            onDateClick = onDateClick,
        )

        // ===== 2. 全天标签区（按天分列）=====
        AllDayRow(
            days = timeline.days,
            onToggleTask = onToggleTask,
        )

        // ===== 3. 时间轴 7 列 =====
        Box(
            modifier = if (timeGridScrollState != null) {
                // 交给外层滚：这里不能再抢 weight，否则整页高度算不出来
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            },
        ) {
            WeekTimeGrid(
                days = timeline.days,
                onToggleTask = onToggleTask,
                externalScrollState = timeGridScrollState,
            )
        }
    }
}

// =====================================================================
// 1. 星期头部
// =====================================================================

@Composable
private fun WeekDayHeader(
    days: List<WeekDayColumn>,
    selectedDate: Long?,
    onDateClick: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AppSpacing.sm),
    ) {
        // 与时间轴左侧刻度列等宽，七天随后按同样宽度平分，日期中心才能和下方框线居中。
        Spacer(Modifier.width(GutterWidth))
        Row(modifier = Modifier.weight(1f)) {
            days.forEach { day ->
                val selected = selectedDate != null && day.date == selectedDate
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(AppSpacing.sm))
                        .clickable { onDateClick(day.date) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = weekDayLabel(day.dayOfWeek),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .then(
                                if (selected) {
                                    Modifier.background(MaterialTheme.colorScheme.primary)
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = dayOfMonth(day.date),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// 2. 全天标签区 —— 按天分列，跟时间轴对齐
// =====================================================================

/**
 * 没有时刻的任务和全天日程摆在这。
 *
 * 关键在于**按天分列**：每个标签就在自己那一天的列里，
 * 跟下面的时间轴对齐，一眼就知道这条是周几的。
 */
@Composable
private fun AllDayRow(
    days: List<WeekDayColumn>,
    onToggleTask: (Task, Boolean) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val itemsByDay = remember(days, primary) { days.map { it.allDayItems(primary) } }
    if (itemsByDay.all { it.isEmpty() }) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 84.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        // 左边留出刻度列的宽度，跟下面的时间轴列对齐
        Spacer(Modifier.width(GutterWidth))
        itemsByDay.forEach { items ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 1.dp),
                // Phase 15 P1-2.2：列间距 2dp -> 4dp，7 列挤在一起看不清哪列是哪列
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items.forEach { item ->
                    AllDayTag(item = item, onToggleTask = onToggleTask)
                }
            }
        }
    }
}

@Composable
private fun AllDayTag(
    item: AllDayItem,
    onToggleTask: (Task, Boolean) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(item.color.copy(alpha = if (item.isCompleted) 0.10f else 0.18f))
            .then(
                if (item.task != null) {
                    // 已完成的点一下是「取消完成」，不是「再完成一次」
                    Modifier.clickable { onToggleTask(item.task, !item.task.isCompleted) }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 3.dp, vertical = 2.dp),
    ) {
        Text(
            text = item.text,
            fontSize = 9.sp,
            lineHeight = 10.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            // Phase 14：已完成的任务继续留在日历里，但划线 + 淡化，一眼分得清
            textDecoration = if (item.isCompleted) TextDecoration.LineThrough else null,
            color = if (item.isCompleted) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

private data class AllDayItem(
    val text: String,
    val color: Color,
    /** 是任务的话，点一下就能勾完成 */
    val task: Task?,
    val isCompleted: Boolean = false,
)

/**
 * 这一天「没有时刻」的条目。
 *
 * 任务带时刻的去时间轴，这里只放两种：
 * - 任务没填截止时刻（或者只填了日期）
 * - 全天日程
 *
 * Phase 20.2：**带时间段的清单项不进这里** —— 它在时间轴上（跨午夜的占两天）。
 */
private fun WeekDayColumn.allDayItems(primary: Color): List<AllDayItem> {
    val result = mutableListOf<AllDayItem>()
    tasks.forEach { task ->
        if (CalendarTaskFilter.isTimed(task)) return@forEach
        val minute = task.dueDate?.let { minuteOfDay(it) }
        if (minute == null) {
            result += AllDayItem(
                text = task.title,
                color = primary,
                task = task,
                isCompleted = task.isCompleted,
            )
        }
    }
    events.filter { it.isEffectivelyAllDay }.forEach { event ->
        result += AllDayItem(text = event.title, color = Color(event.color), task = null)
    }
    // Phase 24B：习惯没有时刻，也进「全天标签区」
    // isMet 复用成「已达标」→ 走删除线 + 淡化的既有渲染
    habits.forEach { habit ->
        result += AllDayItem(
            text = habit.name,
            color = Color(habit.color),
            task = null,
            isCompleted = habit.isMet,
        )
    }
    return result
}

// =====================================================================
// 3. 时间轴 7 列
// =====================================================================

@Composable
private fun WeekTimeGrid(
    days: List<WeekDayColumn>,
    onToggleTask: (Task, Boolean) -> Unit,
    externalScrollState: ScrollState? = null,
) {
    val ownScrollState = rememberScrollState()
    // 外部传了就跟整页一起滚；没传就自己滚
    val scrollState = externalScrollState ?: ownScrollState
    val density = LocalDensity.current
    val nowMinute = remember { DateUtils.currentMinuteOfDay() }
    val todayIndex = remember(days) { days.indexOfFirst { isToday(it.date) } }
    val primary = MaterialTheme.colorScheme.primary

    // Phase 34: 分类名到颜色的映射（在 Composable 层解析，保持下面的纯函数不变）
    val categoryColors = rememberTaskCategoryColors()

    // 周视图首先要能看见本周的实际安排；只有整周都空时才停在“现在”附近。
    val firstArrangementMinute = remember(days, primary, categoryColors) {
        days.flatMap { day -> day.buildWeekBlocks(primary, categoryColors) }
            .minOfOrNull { it.startMinute }
    }
    val focusMinute = firstArrangementMinute ?: nowMinute

    // 有安排时滚到最早一项附近，避免“现在”在深夜时把白天的任务整个滚出屏幕。
    LaunchedEffect(todayIndex, focusMinute) {
        val target = with(density) {
            (focusMinute / 60f * HourHeight.toPx() - 80.dp.toPx()).coerceAtLeast(0f)
        }
        scrollState.scrollTo(target.toInt())
    }

    Column(
        modifier = if (externalScrollState != null) {
            // 外层已经在滚了，这里再加一个 verticalScroll 会打架
            Modifier.fillMaxWidth()
        } else {
            Modifier
                .fillMaxWidth()
                .verticalScroll(ownScrollState)
        },
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(HourHeight * 24),
        ) {
            // 左边：时间刻度
            Column(
                modifier = Modifier
                    .width(GutterWidth)
                    .fillMaxHeight(),
            ) {
                repeat(24) { hour ->
                    Box(
                        modifier = Modifier.height(HourHeight),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Text(
                            text = DateUtils.formatMinutesOfDay(hour * 60),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                }
            }

            // 右边：7 列。按可用宽度显式分列，避免嵌套 Row 在纵向滚动容器里算错权重。
            val gridWidth = maxWidth - GutterWidth
            val columnWidth = if (days.isNotEmpty()) gridWidth / days.size else 0.dp
            days.forEachIndexed { index, day ->
                WeekDayColumnView(
                    day = day,
                    showNowLine = index == todayIndex,
                    nowMinute = nowMinute,
                    primary = primary,
                    modifier = Modifier
                        .width(columnWidth)
                        .height(HourHeight * 24)
                        .offset(x = GutterWidth + columnWidth * index),
                )
            }

            val placedByDay = remember(days, primary, categoryColors) {
                days.map { day -> day.buildWeekBlocks(primary, categoryColors).assignColumns() }
            }
            val hourLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            val dayFrameColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)
            val onSurfaceColor = MaterialTheme.colorScheme.onSurface
            val textPaint = remember(onSurfaceColor) {
                Paint().apply {
                    isAntiAlias = true
                    color = onSurfaceColor.toArgb()
                }
            }
            val blocksDescription = remember(placedByDay) {
                placedByDay.flatten().joinToString("；") { (block, _) -> block.title }
            }
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .semantics { contentDescription = blocksDescription }
                    .pointerInput(placedByDay) {
                        detectTapGestures { position ->
                            val gutterPx = GutterWidth.toPx()
                            val usableWidth = size.width.toFloat() - gutterPx
                            val dayIndex = ((position.x - gutterPx) / (usableWidth / days.size.coerceAtLeast(1)))
                                .toInt()
                            val dayBlocks = placedByDay.getOrNull(dayIndex) ?: return@detectTapGestures
                            val laneCount = dayBlocks.maxOfOrNull { it.second + 1 } ?: 1
                            val dayLeft = gutterPx + dayIndex * usableWidth / days.size.coerceAtLeast(1)
                            val laneWidth = usableWidth / days.size.coerceAtLeast(1) / laneCount
                            val lane = ((position.x - dayLeft) / laneWidth).toInt()
                            val minute = position.y / (HourHeight.toPx() / 60f)
                            dayBlocks.firstOrNull { (block, col) ->
                                col == lane && minute >= block.startMinute && minute <= block.endMinute
                            }?.first?.task?.let { task -> onToggleTask(task, !task.isCompleted) }
                        }
                    },
            ) {
                val gutterPx = GutterWidth.toPx()
                val usableWidth = (size.width - gutterPx).coerceAtLeast(0f)
                val dayWidth = usableWidth / days.size.coerceAtLeast(1)
                val pixelsPerMinute = HourHeight.toPx() / 60f
                drawLine(
                    color = hourLineColor,
                    start = Offset(gutterPx, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1f,
                )
                repeat(24) { hour ->
                    val y = hour * HourHeight.toPx()
                    drawLine(
                        color = hourLineColor,
                        start = Offset(gutterPx, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                    )
                }
                // 每天用极淡的圆角框线独立框住；留出一点列间距，让相邻日期仍能看出分界。
                val frameInset = 1.25.dp.toPx()
                repeat(days.size) { dayIndex ->
                    val frameWidth = (dayWidth - frameInset * 2).coerceAtLeast(1f)
                    drawRoundRect(
                        color = dayFrameColor,
                        topLeft = Offset(
                            x = gutterPx + dayIndex * dayWidth + frameInset,
                            y = 0f,
                        ),
                        size = Size(frameWidth, size.height),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                }
                placedByDay.forEachIndexed { dayIndex, placed ->
                    val laneCount = placed.maxOfOrNull { it.second + 1 } ?: 1
                    val laneWidth = dayWidth / laneCount
                    placed.forEach { (block, lane) ->
                        val left = gutterPx + dayIndex * dayWidth + lane * laneWidth + 1.dp.toPx()
                        val top = block.startMinute * pixelsPerMinute
                        val height = ((block.endMinute - block.startMinute) * pixelsPerMinute)
                            .coerceAtLeast(18.dp.toPx())
                        val width = (laneWidth - 2.dp.toPx()).coerceAtLeast(4.dp.toPx())
                        val corner = CornerRadius(4.dp.toPx())
                        drawRoundRect(
                            color = block.color.copy(alpha = if (block.isCompleted) 0.14f else 0.30f),
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = corner,
                        )
                        drawRoundRect(
                            color = block.color.copy(alpha = 0.65f),
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = corner,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        textPaint.textSize = 9.sp.toPx()
                        drawContext.canvas.nativeCanvas.drawText(
                            block.title.take(4),
                            left + 4.dp.toPx(),
                            top + minOf(height - 2.dp.toPx(), textPaint.textSize + 3.dp.toPx()),
                            textPaint,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 周一~周日里的一列。
 *
 * 列窄（360dp 屏上每列 40dp 出头），所以块里的字很小 —— 能认出是「高等数学」就行，
 * 想读全名点进日视图。
 */
@Composable
private fun WeekDayColumnView(
    day: WeekDayColumn,
    showNowLine: Boolean,
    nowMinute: Int,
    primary: Color,
    modifier: Modifier = Modifier,
) {
    // 横线颜色在父层取一次：主题切换时父层重组 → 新颜色传下去
    val hourLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    Box(modifier = modifier.fillMaxHeight()) {
        // 整点横线（独立子组件：颜色没变时这 24 个 Box 整段跳过）
        HourGridLines(hourLineColor)

        // 「现在」线：只画在今天那一列，左边带个小圆点。
        //
        // 用固定的 `now` 语义色（#B45309），不跟主题色走 ——
        // 「现在」是时间事实，不是品牌偏好。之前用 colorScheme.error（红），
        // 跟「冲突 / 逾期」撞色，看到一条红线会以为出错了。
        val nowInk = LocalAppColors.current.nowInk
        if (showNowLine) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(nowInk)
                    .align(Alignment.TopStart)
                    .offset(y = HourHeight * (nowMinute / 60f)),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(nowInk)
                    .align(Alignment.TopStart)
                    .offset(x = (-4).dp, y = HourHeight * (nowMinute / 60f) - 3.dp),
            )
        }
    }
}

/**
 * 一列里的 24 条整点横线。
 *
 * 单独抽成一个子 Composable：入参只有一个 [Color]（稳定类型），
 * 父组件重组而颜色没变时，这 24 个 Box 整段跳过、不必重建。
 *
 * 布局与原先写在 [WeekDayColumnView] 里完全一致：
 * 同样 24 个 1dp 高的 Box、同样 TopStart 对齐、同样按 [HourHeight] 逐小时下移。
 */
@Composable
private fun BoxScope.HourGridLines(color: Color) {
    repeat(24) { hour ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(color)
                .align(Alignment.TopStart)
                .offset(y = HourHeight * hour),
        )
    }
}

/** 一列里要画哪些块：课程 + 带时刻的事件 + 带时刻的清单项。 */
private fun WeekDayColumn.buildWeekBlocks(
    primary: Color,
    categoryColors: CategoryColorMap = emptyMap(),
): List<WeekBlock> {
    val courseBlocks = courses.flatMap { course ->
        course.sessionsOn(course.dayOfWeek).map { session ->
            WeekBlock(
                title = course.name,
                startMinute = session.startTime,
                endMinute = session.endTime,
                color = Color(course.color),
                task = null,
            )
        }
    }
    val eventBlocks = events.mapNotNull { event ->
        if (event.isEffectivelyAllDay) return@mapNotNull null
        val startMillis = event.startTime ?: return@mapNotNull null
        val endMillis = event.endTime ?: startMillis
        val segment = CalendarTimeRange.segmentOn(startMillis, endMillis, date)
            ?: return@mapNotNull null
        WeekBlock(
            title = event.title,
            startMinute = segment.startMinute,
            endMinute = segment.endMinute,
            color = Color(event.color),
            task = null,
            crossesMidnight = segment.crossesMidnight,
        )
    }
    val taskBlocks = tasks.mapNotNull { task ->
        if (CalendarTaskFilter.isTimed(task)) {
            val segment = CalendarTaskFilter.segmentOn(task, date) ?: return@mapNotNull null
            return@mapNotNull WeekBlock(
                title = task.title,
                startMinute = segment.startMinute,
                endMinute = segment.endMinute,
                color = taskScheduleColor(task, primary, categoryColors),
                task = task,
                isCompleted = task.isCompleted,
                crossesMidnight = segment.crossesMidnight,
            )
        }
        val due = task.dueDate ?: return@mapNotNull null
        val minute = minuteOfDay(due) ?: return@mapNotNull null
        WeekBlock(
            title = task.title,
            startMinute = minute,
            endMinute = minute + 60,
            color = taskScheduleColor(task, primary, categoryColors),
            task = task,
            isCompleted = task.isCompleted,
        )
    }
    return (courseBlocks + eventBlocks + taskBlocks).sortedBy { it.startMinute }
}

/**
 * 同一天里时间重叠的块平分成几列并排。
 *
 * 贪心：找一个已经结束的列放进去，没有就新开一列。
 */
private fun List<WeekBlock>.assignColumns(): List<Pair<WeekBlock, Int>> {
    val result = mutableListOf<Pair<WeekBlock, Int>>()
    val columnEnds = mutableListOf<Int>()
    forEach { block ->
        var target = -1
        for (i in columnEnds.indices) {
            if (columnEnds[i] <= block.startMinute) {
                target = i
                break
            }
        }
        if (target < 0) {
            columnEnds += block.endMinute
            target = columnEnds.size - 1
        } else {
            columnEnds[target] = block.endMinute
        }
        result += block to target
    }
    return result
}

private data class WeekBlock(
    val title: String,
    val startMinute: Int,
    val endMinute: Int,
    val color: Color,
    /** 是任务的话，点一下就能勾完成 */
    val task: Task?,
    /** 已完成：划线 + 淡化 */
    val isCompleted: Boolean = false,
    /** Phase 20.7：属于跨午夜的时段（这一截画到 24:00 / 从 00:00 开始） */
    val crossesMidnight: Boolean = false,
)

// =====================================================================
// 小工具
// =====================================================================

/** dayOfWeek（1 = 周一 … 7 = 周日）→ 单字 */
private fun weekDayLabel(dayOfWeek: Int): String = when (dayOfWeek) {
    1 -> "一"
    2 -> "二"
    3 -> "三"
    4 -> "四"
    5 -> "五"
    6 -> "六"
    else -> "日"
}

private fun dayOfMonth(dateMillis: Long): String {
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochMilli(dateMillis).atZone(zone).toLocalDate().dayOfMonth.toString()
}
