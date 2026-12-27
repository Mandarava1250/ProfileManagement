package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.components.AppCard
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
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** 左边时间刻度列的宽度 —— 全天标签区也要留出这么多，两边才对得齐 */
// 图 1 的时间刻度是更宽的 12 小时制文字（10 AM / 12 PM），左侧留 58dp。
private val GutterWidth = 58.dp

/** 一小时占多高 */
private val HourHeight = 46.dp

/** 把当天分钟数换算为时间轴纵向偏移；方便测试，避免只靠目测当前线位置。 */
internal fun weekMinuteOffset(minuteOfDay: Int, hourHeightDp: Float): Float =
    hourHeightDp * (minuteOfDay.coerceIn(0, 24 * 60) / 60f)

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
    onTaskClick: (Task) -> Unit = {},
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

        UndatedTaskRow(
            tasks = timeline.undatedTasks,
            onTaskClick = onTaskClick,
        )

        // ===== 2. 全天标签区（按天分列）=====
        AllDayRow(
            days = timeline.days,
            onTaskClick = onTaskClick,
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
                onTaskClick = onTaskClick,
                externalScrollState = timeGridScrollState,
            )
        }
    }
}

@Composable
private fun UndatedTaskRow(
    tasks: List<Task>,
    onTaskClick: (Task) -> Unit,
) {
    if (tasks.isEmpty()) return
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.xs),
        contentPadding = PaddingValues(AppSpacing.xs),
    ) {
        Text(
            text = "无日期任务",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = 2.dp),
        )
        tasks.forEach { task ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTaskClick(task) }
                    .padding(horizontal = AppSpacing.xs, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else null,
                    color = if (task.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f),
                )
            }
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
    onTaskClick: (Task) -> Unit,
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
                    AllDayTag(item = item, onTaskClick = onTaskClick)
                }
            }
        }
    }
}

@Composable
private fun AllDayTag(
    item: AllDayItem,
    onTaskClick: (Task) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(item.color.copy(alpha = if (item.isCompleted) 0.10f else 0.18f))
            .then(
                if (item.task != null) {
                    Modifier.clickable { onTaskClick(item.task) }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 3.dp, vertical = 2.dp),
    ) {
        Text(
            text = item.text,
            fontSize = 10.sp,
            lineHeight = 12.sp,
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
    /** 是任务的话，点一下进入任务详情 */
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
        if (CalendarTaskFilter.shouldShowInWeekAllDay(task)) {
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
    onTaskClick: (Task) -> Unit,
    externalScrollState: ScrollState? = null,
) {
    val ownScrollState = rememberScrollState()
    // 外部传了就跟整页一起滚；没传就自己滚
    val scrollState = externalScrollState ?: ownScrollState
    val density = LocalDensity.current
    var nowMinute by remember { mutableIntStateOf(DateUtils.currentMinuteOfDay()) }
    var todayIndex by remember(days) { mutableIntStateOf(days.indexOfFirst { isToday(it.date) }) }
    LaunchedEffect(days) {
        nowMinute = DateUtils.currentMinuteOfDay()
        todayIndex = days.indexOfFirst { isToday(it.date) }
        while (true) {
            delay(60_000L)
            nowMinute = DateUtils.currentMinuteOfDay()
            todayIndex = days.indexOfFirst { isToday(it.date) }
        }
    }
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
        Box(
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
                        // 必须撑满左侧刻度列，TopEnd 才会相对 GutterWidth 对齐；
                        // 只写 height 时 Box 会收缩到文字宽度，长刻度便从 x=0 开始被裁切。
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(HourHeight),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Text(
                            text = weekHourLabel(hour),
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }

            // 右边：7 列。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(HourHeight * 24),
            ) {
                Spacer(Modifier.width(GutterWidth))
                days.forEachIndexed { index, day ->
                    WeekDayColumnView(
                        day = day,
                        showNowLine = index == todayIndex,
                        nowMinute = nowMinute,
                        primary = primary,
                        categoryColors = categoryColors,
                        onTaskClick = onTaskClick,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

/** 周视图左侧时间轴：12 小时制 + AM/PM（10 AM / 12 PM / 1 PM … 12 AM）。 */
private fun weekHourLabel(hour: Int): String = when (hour) {
    0 -> "12 AM"
    12 -> "12 PM"
    in 1..11 -> "$hour AM"
    else -> "${hour - 12} PM"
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
    categoryColors: CategoryColorMap,
    onTaskClick: (Task) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hourLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val placed = remember(day, primary, categoryColors) {
        day.buildWeekBlocks(primary, categoryColors).assignColumns()
    }
    val laneCount = placed.maxOfOrNull { it.second + 1 } ?: 1
    val blocksByLane = remember(placed, laneCount) {
        placed.groupBy(
            keySelector = { it.second },
            valueTransform = { it.first },
        )
    }

    Box(modifier = modifier.fillMaxHeight()) {
        HourGridLines(hourLineColor)

        // 列内容：时间块是真实可点击组件，不依赖 Canvas 手工命中计算。
        Row(modifier = Modifier.fillMaxSize()) {
            repeat(laneCount) { lane ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    blocksByLane[lane].orEmpty().forEach { block ->
                        WeekTimelineBlock(
                            block = block,
                            onTaskClick = onTaskClick,
                        )
                    }
                }
            }
        }

        // 「现在」线：用共享坐标系直接按分钟数定位，切换周数据后会重新计算今天。
        val nowInk = LocalAppColors.current.nowInk
        if (showNowLine) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(nowInk)
                    .align(Alignment.TopStart)
                    .offset(y = weekMinuteOffset(nowMinute, HourHeight.value).dp),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(nowInk)
                    .align(Alignment.TopStart)
                    .offset(
                        x = (-4).dp,
                        y = weekMinuteOffset(nowMinute, HourHeight.value).dp - 3.dp,
                    ),
            )
        }
    }
}

@Composable
private fun WeekTimelineBlock(
    block: WeekBlock,
    onTaskClick: (Task) -> Unit,
) {
    val height = (HourHeight * ((block.endMinute - block.startMinute) / 60f))
        .coerceAtLeast(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 1.dp)
            .offset(y = weekMinuteOffset(block.startMinute, HourHeight.value).dp)
            .height(height)
            .clip(RoundedCornerShape(4.dp))
            .background(block.color.copy(alpha = if (block.isCompleted) 0.14f else 0.30f))
            .then(
                if (block.task != null) {
                    Modifier.clickable { onTaskClick(block.task) }
                } else {
                    Modifier
                }
            ),
    ) {
        Text(
            text = block.title,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (block.isCompleted) TextDecoration.LineThrough else null,
            color = if (block.isCompleted) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
        if (block.crossesMidnight) {
            Text(
                text = "跨天",
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 1,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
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
        // 规则：只有已有开始时间（含开始+结束）的任务才进入时间轴。
        // 没有起止时间段的任务即使截止时间带有时刻，也放到日期下方。
        if (CalendarTaskFilter.shouldShowInWeekAllDay(task)) return@mapNotNull null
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
    /** 是任务时，点一下进入任务详情 */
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
