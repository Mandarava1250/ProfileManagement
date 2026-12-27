package com.example.personalassistant.feature.timetable.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.components.CanvasSurface
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.domain.model.resolvedLocation
import com.example.personalassistant.feature.timetable.domain.model.resolvedTeacher
import com.example.personalassistant.feature.timetable.presentation.CourseSlotStatus
import com.example.personalassistant.feature.timetable.presentation.statusLabel
// Phase 28：时间线上画的也是「课时块」（一门课的一个课时）。
// 别名导入的原因同 TimetableGrid：本包里已有一个同名的 `CourseSlot`（布局结果类）。
import com.example.personalassistant.feature.timetable.presentation.CourseSlot as Slot
import java.time.LocalDate

/**
 * 课表「时间线」视图 —— Phase 26 的双视图之一。
 *
 * ## 为什么要有两个视图
 *
 * 整周网格适合看**分布**（哪天几节课、空不空），但不适合看**具体是什么课**
 * —— 一列 60dp，课程名截得只剩两个字，「高等数学 A」和「体育」长得一样。
 *
 * 时间线反过来：一天一列到底，课程名、地点、教师全部读得全，
 * 代价是看不到整周的空档。两件事本来就得来回看，所以做成两个标签。
 *
 * ## 只显示课程
 *
 * 这里**不显示日程**。课表模块没有 Event 数据源，日程归日历模块
 * （见 [com.example.personalassistant.feature.calendar]）。
 * 原型 D3 里那两行日程是画给「课程 + 日程」混合的场景的，
 * 放进课表会出现一行永远空着的地方。
 *
 * @param selectedDay 当前选中的星期（1..7）
 * @param weekStart 本周周一，用于日期条上的日期数字
 * @param onSlotAction 长按课块触发的**例外操作**（Phase 31 3.1：停课 / 改期 / 取消例外）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimetableTimelineView(
    slotsByDay: Map<Int, List<Slot>>,
    selectedDay: Int,
    onSelectDay: (Int) -> Unit,
    onCourseClick: (Course) -> Unit,
    onSlotAction: (Slot, CourseSlotAction) -> Unit,
    modifier: Modifier = Modifier,
    weekStart: LocalDate = currentWeekStart(),
    timeSlotSchedule: TimeSlotSchedule = TimeSlotSchedule.default(),
    /**
     * 是否画顶部的 7 天日期条。
     *
     * 整周网格视图下方那段「今日课程」不要日期条 —— 上面已经有一排星期表头了，
     * 再画一遍是重复。
     */
    showDateStrip: Boolean = true,
) {
    val today = remember { LocalDate.now() }
    val todayDayOfWeek = remember { today.dayOfWeek.value }
    val nowInk = LocalAppColors.current.nowInk
    val nowMinute = remember { DateUtils.currentMinuteOfDay() }

    // Phase 28：一天的几行 = 一天的几个课时（同一门课两个课时就是两行）
    val slots = slotsByDay[selectedDay].orEmpty()

    Column(modifier = modifier.fillMaxWidth()) {
        // ===== 日期条：7 天，今天高亮 =====
        if (showDateStrip) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                (1..7).forEach { day ->
                    val date = weekStart.plusDays((day - 1).toLong())
                    val isSelected = day == selectedDay
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectDay(day) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = dayLabels[day - 1],
                            fontSize = 11.sp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                        )
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${date.dayOfMonth}",
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        val surfaces = LocalAppSurfaces.current
        HorizontalDivider(
            thickness = 1.dp,
            color = surfaces.divider,
        )

        if (slots.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = 12.dp, end = 12.dp, bottom = 84.dp),
            ) {
                Spacer(Modifier.width(70.dp))
                CanvasSurface(modifier = Modifier.weight(1f).fillMaxSize()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(AppSpacing.lg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "这一天没有课",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            return@Column
        }

        // ===== 课时时间线 =====
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 12.dp, end = 12.dp, bottom = 84.dp),
        ) {
            // 时间列留在画布外；画布从时间列右侧开始，只承载课程内容。
            CanvasSurface(
                modifier = Modifier.fillMaxSize().padding(start = 70.dp),
            ) {}
            LazyColumn(modifier = Modifier.fillMaxSize()) {
            // 「现在」标记插在「下一节课」之前 —— 今天的课才插。
            // ⚠️ 按**课时**的开始时间比：一门课同一天的第二个课时才是真正的「下一节」。
            val nowIndex = if (selectedDay == todayDayOfWeek) {
                slots.indexOfFirst { it.session.startTime > nowMinute }
                    .let { if (it < 0) slots.size else it }
            } else {
                -1
            }

            itemsIndexed(slots) { index, slot ->
                if (index == nowIndex) {
                    NowMarker(nowInk = nowInk, nowMinute = nowMinute)
                }
                TimelineCourseRow(
                    slot = slot,
                    timeSlotSchedule = timeSlotSchedule,
                    onClick = { onCourseClick(slot.course) },
                    onSlotAction = onSlotAction,
                )
            }
            if (nowIndex == slots.size) {
                item { NowMarker(nowInk = nowInk, nowMinute = nowMinute) }
            }
            }
        }
    }
}

/**
 * 一行课时：44dp 时刻列 + 3dp 竖条 + 课程名 + 地点 / 教师
 *
 * 时刻取的是**课时**的起止时间（不是课程的主时段镜像）——
 * 同一门课同一天的两个课时在时间线上是两行，时刻各不相同。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineCourseRow(
    slot: Slot,
    timeSlotSchedule: TimeSlotSchedule,
    onClick: () -> Unit,
    onSlotAction: (Slot, CourseSlotAction) -> Unit,
) {
    val course = slot.course
    val session = slot.session
    val periodLabel = remember(session.startTime, session.endTime, timeSlotSchedule.periods) {
        val startPeriod = timeSlotSchedule.periods.firstOrNull {
            it.startMinutes == session.startTime
        }
        val endPeriod = timeSlotSchedule.periods.firstOrNull {
            it.endMinutes == session.endTime
        }
        if (startPeriod != null && endPeriod != null) {
            if (startPeriod.index == endPeriod.index) {
                "第 ${startPeriod.index} 节"
            } else {
                "第 ${startPeriod.index}–${endPeriod.index} 节"
            }
        } else {
            null
        }
    }
    // 旧数据 / 导入数据可能把颜色存成完全透明；时间线必须有 3dp 色条，
    // 此时回落到品牌色，避免课程像缺了一块视觉锚点。
    val courseColor = Color(course.color).let { color ->
        if (color.alpha == 0f) MaterialTheme.colorScheme.primary else color
    }
    // Phase 30 P6.3：停课 → 灰色竖条 + 名字划线；改期 → 标一句「已改期」
    //
    // 时间线比网格宽裕得多，所以地点 / 教师照常显示。
    val suspended = slot.status == CourseSlotStatus.SUSPENDED
    val barColor = if (suspended) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    } else {
        courseColor
    }
    // Phase 31 3.1：长按 → 停课 / 改期菜单
    //
    // 每一行是 LazyColumn 里的独立 item，remember 的作用域天然按行隔离 ——
    // 不会出现「菜单开到别的行上」的问题。
    var menuOpen by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 单击 = 进课程编辑页；长按 = 例外菜单（Phase 31 3.1）
                .combinedClickable(
                    onClick = { onClick() },
                    onLongClickLabel = "停课或改期",
                    onLongClick = { menuOpen = true },
                )
                .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            // 46dp 时刻列
            Column(
                modifier = Modifier.width(46.dp),
            ) {
                Text(
                    text = DateUtils.formatMinutesOfDay(session.startTime),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = if (suspended) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                )
                Text(
                    text = periodLabel ?: DateUtils.formatMinutesOfDay(session.endTime),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(AppSpacing.sm))

            // 3dp 分类色竖条 + 内容
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(barColor),
                )
                Spacer(Modifier.width(AppSpacing.sm))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.name,
                        style = AppRowTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = if (suspended) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        // 停课 → 划线
                        textDecoration = if (suspended) TextDecoration.LineThrough else null,
                    )
                    // Phase 30 P6.3：例外标注（「已停课」/「已改期至 11/6」/「已改期」）
                    val label = slot.statusLabel()
                    if (label != null) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    // v3：地点 / 教师合并成一行「地点 · 教师」
                    val sessionLocation = session.resolvedLocation(course.location)
                    val sessionTeacher = session.resolvedTeacher(course.teacher)
                    val detail = listOf(sessionLocation, sessionTeacher)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (detail.isNotBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
        // Phase 31 3.1：停课 / 改期菜单
        //
        // 菜单挂在**这一行**上（Popup 独立窗口）—— 不会被 LazyColumn 裁掉。
        CourseSlotExceptionMenu(
            expanded = menuOpen,
            slot = slot,
            onDismiss = { menuOpen = false },
            onSuspend = {
                menuOpen = false
                onSlotAction(slot, CourseSlotAction.SUSPEND)
            },
            onMove = {
                menuOpen = false
                onSlotAction(slot, CourseSlotAction.MOVE)
            },
            onCancel = {
                menuOpen = false
                onSlotAction(slot, CourseSlotAction.CANCEL)
            },
        )
    }
}

/** 「现在」标记行 —— 2dp 横线 + 8dp 圆点 + 时刻文字 */
@Composable
private fun NowMarker(
    nowInk: Color,
    nowMinute: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.md, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(nowInk),
        )
        Spacer(Modifier.width(7.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(nowInk),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = "${DateUtils.formatMinutesOfDay(nowMinute)} 现在",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = nowInk,
        )
    }
}

/** 周一到周日 */
private val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 本周周一 */
private fun currentWeekStart(): LocalDate {
    val today = LocalDate.now()
    return today.minusDays((today.dayOfWeek.value - 1).toLong())
}
