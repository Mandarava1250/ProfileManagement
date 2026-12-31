package com.example.personalassistant.feature.timetable.presentation.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.presentation.CourseSlot
import java.time.LocalDate
import kotlin.math.floor

/**
 * 时间线视图：七天并列、可横向拖动的宽列课程画布。
 *
 * 表头和课程区共用同一个横向 ScrollState 与列宽，时间刻度固定在左侧。
 * 画布内的横向拖动由这里消费；画布外切周由页面外壳处理。
 */
val TIMELINE_MIN_DAY_WIDTH = TIMETABLE_DAY_COLUMN_MIN_WIDTH

internal data class TimelineColumnWidths(
    val regular: Dp,
    val last: Dp,
)

internal fun timelineColumnWidths(canvasViewportWidth: Dp): TimelineColumnWidths {
    val fitted = (canvasViewportWidth.value / 7f).let { floor(it.toDouble()).toFloat() }.dp
    if (fitted < TIMELINE_MIN_DAY_WIDTH) {
        return TimelineColumnWidths(TIMELINE_MIN_DAY_WIDTH, TIMELINE_MIN_DAY_WIDTH)
    }
    // 把不足 1dp 的余量补给最后一列，避免右边缘出现缝或额外滚动。
    val last = fitted + (canvasViewportWidth - fitted * 7f)
    return TimelineColumnWidths(fitted, last)
}

@Composable
fun TimetableWeekTimelineView(
    slotsByDay: Map<Int, List<CourseSlot>>,
    onCourseClick: (Course) -> Unit,
    onSlotAction: (CourseSlot, CourseSlotAction) -> Unit,
    weekStart: LocalDate,
    timeSlotSchedule: TimeSlotSchedule,
    currentDayOfWeek: Int?,
    modifier: Modifier = Modifier,
    outsideSwipeModifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val canvasViewportWidth = maxOf(0.dp, maxWidth - TIMETABLE_AXIS_WIDTH)
        val columnWidths = timelineColumnWidths(canvasViewportWidth)
        val horizontalState = rememberScrollState()
        val headerHeight = TIMETABLE_HEADER_HEIGHT
        val dividerHeight = TIMETABLE_DIVIDER_THICKNESS
        val gridHeight = maxOf(120.dp, maxHeight - headerHeight - dividerHeight)

        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(
                    modifier = Modifier
                        .width(TIMETABLE_AXIS_WIDTH)
                        .then(outsideSwipeModifier),
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalState),
                ) {
                    DayHeaderRow(
                        weekStart = weekStart,
                        columnWidth = columnWidths.regular,
                        lastColumnWidth = columnWidths.last,
                    )
                }
            }
            HorizontalDivider(thickness = dividerHeight)
            TimetableGrid(
                slotsByDay = slotsByDay,
                onCourseClick = onCourseClick,
                timeSlotSchedule = timeSlotSchedule,
                onSlotAction = onSlotAction,
                currentDayOfWeek = currentDayOfWeek,
                columnWidth = columnWidths.regular,
                lastColumnWidth = columnWidths.last,
                hScrollState = horizontalState,
                showCourseMeta = true,
                axisModifier = outsideSwipeModifier,
                viewportHeight = gridHeight,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
