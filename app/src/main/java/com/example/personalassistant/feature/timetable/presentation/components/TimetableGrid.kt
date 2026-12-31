package com.example.personalassistant.feature.timetable.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.ui.components.CanvasSurface
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.domain.model.resolvedLocation
import com.example.personalassistant.feature.timetable.domain.model.resolvedTeacher
import com.example.personalassistant.feature.timetable.presentation.CourseSlotStatus
import com.example.personalassistant.feature.timetable.presentation.statusLabel
// Phase 28：课表上画的是「课时块」（一门课的一个课时）。
// 这里用别名导入，是因为本包里已经有一个同名的 `CourseSlot` —— 那是
// TimetableLayout 里算「块画在哪、多高」用的布局结果类，两者不是一回事。
import com.example.personalassistant.feature.timetable.presentation.CourseSlot as Slot

/**
 * 周视图网格（纵向滚动 + 7 列自适应宽度）
 *
 * 视觉：左侧一列整点时间轴 + 右侧 7 列课程方格
 *
 * ## Phase 28：一个课时 = 一个块
 *
 * 以前一门课画一个块；现在**每个课时各画一块**（同一门课的多个块同色）。
 * 块的位置与高度**只跟课时的起止时间有关**（[courseSlot]），
 * 不再读课程身上的「主时段镜像」—— 一门课最后一个课时可能比另一门课晚得多。
 *
 * ## 尺寸基准（Phase 26）
 *
 * - 每分钟 [MINUTE_HEIGHT_DP] dp（与设备高度无关）
 * - 左侧时间轴 [TIMETABLE_AXIS_WIDTH] = 44dp
 * - 右侧 7 列按可用宽度等分；横向手势交给课表页切换周数
 * - 网格可视高 [TIMETABLE_GRID_VIEWPORT_HEIGHT] = 312dp
 *
 * ## 为什么列要固定宽 + 横向滑
 *
 * 之前是「左轴 + 右 7 列 weight=1f 均分剩余宽度」。在 360dp 屏上每列只有
 * (360 - 44) / 7 ≈ 45dp，课程名只能显示两三个字就被截断，而横向其实还有富余：
 * 7 列 × 60dp = 420dp，比可用宽度宽，本来就该能滑。
 *
 * ## 时间轴为什么改成「只画整点」
 *
 * 原来每节课一格，格里塞三行字（节号 + 开始 + 结束）。44dp 的轴宽装不下，
 * 于是节号被挤、时刻被截，而且「节号」这件事在竖向的表里几乎没有信息量。
 * 现在只标整点（08:00 / 09:00 …），跟网格的横向刻度对齐，一眼能定位。
 */
private val MINUTE_HEIGHT_DP = TIMETABLE_MINUTE_HEIGHT_DP

/**
 * 左侧时间轴的固定宽度。
 *
 * ⚠️ **导出为公开常量是刻意的**：TimetableScreen 的 DayHeaderRow 必须与本 grid 的
 * 7 列共用同一套横向基准 —— header 左侧补一个同宽 Spacer 才能对齐。
 * 以前 `val axisWidth = 56.dp` 是函数内的局部变量，header 那边无从引用，
 * 只好各自硬编码，结果两边宽度漂移（实测周一列被顶到最右、标签被切一半）。
 * 现在两边引用同一个值，改宽度只需改这一处。
 */
/** 网格的可视高度。超出的部分在网格内部纵向滚动。 */
val TIMETABLE_GRID_VIEWPORT_HEIGHT = 312.dp

/**
 * 周视图网格。
 *
 * @param currentDayOfWeek 今天（1..7）；非 null 时该列画「当前时刻」线
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimetableGrid(
    slotsByDay: Map<Int, List<Slot>>,
    onCourseClick: (Course) -> Unit,
    timeSlotSchedule: TimeSlotSchedule,
    /**
     * 长按课块触发的**例外操作**（Phase 31 3.1：停课 / 改期 / 取消例外）
     */
    onSlotAction: (Slot, CourseSlotAction) -> Unit,
    modifier: Modifier = Modifier,
    viewportHeight: Dp = TIMETABLE_GRID_VIEWPORT_HEIGHT,
    currentDayOfWeek: Int? = null,
    /** 固定列宽；null 表示按可用宽度等分七天。 */
    columnWidth: Dp? = null,
    lastColumnWidth: Dp? = null,
    /** 固定列宽模式下，和表头共用的横向滚动状态。 */
    hScrollState: ScrollState? = null,
    /** 宽列时间线显示教室 / 教师；窄列整周网格只显示课程名。 */
    showCourseMeta: Boolean = false,
    /** 时间轴在画布外，可由页面挂接切周等手势。 */
    axisModifier: Modifier = Modifier,
) {
    val days = (1..7).toList()
    // Phase 28：纵向范围 = 课时表范围 ∪ 所有**课时**的范围。
    //
    // 为什么不能只看课程：一门课最后一个课时可能比另一门课晚得多
    // （主时段在周一、最后一个课时在周五晚上）。只按主时段算，
    // 那个晚课时会落到网格内容高度之外 → 直接被裁掉看不见。
    val allSlots = slotsByDay.values.flatten()
    val firstStart = minOf(
        timeSlotSchedule.firstStart,
        allSlots.minOfOrNull { it.session.startTime } ?: timeSlotSchedule.firstStart,
    )
    val lastEnd = maxOf(
        timeSlotSchedule.lastEnd,
        allSlots.maxOfOrNull { it.session.endTime } ?: timeSlotSchedule.lastEnd,
    )
    val totalMinutes = (lastEnd - firstStart).coerceAtLeast(60)
    val contentHeight = (totalMinutes * MINUTE_HEIGHT_DP).dp

    val vScroll = rememberScrollState()
    val nowInk = LocalAppColors.current.nowInk
    // 「现在」的时刻每分钟才算一次；课表打开着不动的话没必要反复重算。
    val nowMinute = remember { DateUtils.currentMinuteOfDay() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(viewportHeight),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(vScroll),
        ) {
            Row(modifier = Modifier.height(contentHeight)) {
                // ============ 左侧：时间轴（固定，不随横向滚动）============
                HourAxis(
                    firstStart = firstStart,
                    lastEnd = lastEnd,
                    modifier = axisModifier
                        .width(TIMETABLE_AXIS_WIDTH)
                        .height(contentHeight),
                )

                // ============ 右侧：7 列课程区 ============
                CanvasSurface(
                    modifier = Modifier
                        .weight(1f)
                        .height(contentHeight),
                ) {
                    val guideColor = LocalAppSurfaces.current.divider
                    val firstHour = ((firstStart + 59) / 60) * 60
                    var guideMinute = firstHour
                    while (guideMinute <= lastEnd) {
                        Box(
                            modifier = Modifier
                                .offset(
                                    y = ((guideMinute - firstStart) *
                                        TIMETABLE_MINUTE_HEIGHT_DP).dp,
                                )
                                .fillMaxWidth()
                                .height(TIMETABLE_DIVIDER_THICKNESS)
                                .background(guideColor.copy(alpha = 0.55f)),
                        )
                        guideMinute += 60
                    }
                    val contentModifier = if (columnWidth != null) {
                        Modifier
                            .horizontalScroll(hScrollState ?: rememberScrollState())
                            .height(contentHeight)
                    } else {
                        Modifier.fillMaxSize()
                    }
                    Row(modifier = contentModifier) {
                        days.forEach { day ->
                            val dayModifier = if (columnWidth != null) {
                                Modifier.width(
                                    if (day == 7) lastColumnWidth ?: columnWidth else columnWidth,
                                )
                            } else {
                                Modifier.weight(1f)
                            }
                            DayColumn(
                                day = day,
                                slots = slotsByDay[day].orEmpty(),
                                firstStart = firstStart,
                                lastEnd = lastEnd,
                                onCourseClick = onCourseClick,
                                onSlotAction = onSlotAction,
                                isToday = day == currentDayOfWeek,
                                nowMinute = nowMinute,
                                nowInk = nowInk,
                                showCourseMeta = showCourseMeta,
                                modifier = dayModifier.height(contentHeight),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 左侧时间轴：只标整点。
 *
 * 每一行 = 一小时（60 分钟 × [MINUTE_HEIGHT_DP] = 60dp），标签绝对定位到那一小时
 * 的起始处。标签用 `offset` 而不是 `padding` —— padding 会把内容从容器里扣掉，
 * 绝对定位的标签会被推下去（跟课程卡那个 bug 同源）。
 */
@Composable
private fun HourAxis(
    firstStart: Int,
    lastEnd: Int,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        // 从第一个整点开始（firstStart 不一定是整点，比如 08:10 就从 09:00 起标）
        val firstHour = ((firstStart + 59) / 60) * 60
        var minute = firstHour
        while (minute <= lastEnd) {
            val topDp = ((minute - firstStart) * MINUTE_HEIGHT_DP).dp
            Box(
                modifier = Modifier
                    .offset(y = topDp + 2.dp)
                    .padding(start = 2.dp),
            ) {
                Text(
                    text = DateUtils.formatMinutesOfDay(minute),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            minute += 60
        }
    }
}

/**
 * 单日列：Box 绝对定位容器 + 课时按分钟绝对位置
 *
 * - **一个课时 = 一个 Box**，top = (startMinutes - firstStart) × MINUTE_HEIGHT_DP
 * - 跨节 / 跨午休的课，按课时的 startTime/endTime 实际位置渲染
 * - 同一门课的多个块用**同一个课程色**（取 [Slot.course] 的颜色）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayColumn(
    day: Int,
    slots: List<Slot>,
    firstStart: Int,
    lastEnd: Int,
    onCourseClick: (Course) -> Unit,
    onSlotAction: (Slot, CourseSlotAction) -> Unit,
    isToday: Boolean,
    nowMinute: Int,
    nowInk: Color,
    showCourseMeta: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // 当前打开菜单的块（Phase 31 3.1）
    //
    // 记的是**块对象**而不是「第几个」—— 位置会随列表增删漂移，
    // 一漂菜单就开到别的块上，用户会以为点错了。
    var menuSlot by remember { mutableStateOf<Slot?>(null) }
    // Phase 31 第五批：同一时段重叠的块并列宽度，避免后画的盖住先画的。
    //
    // 算式放在 [assignSlotColumns]（纯函数，JVM 单测可直接覆盖）。
    val columns = remember(slots) {
        assignSlotColumns(slots.map { SlotInterval(it.session.startTime, it.session.endTime) })
    }
    BoxWithConstraints(modifier = modifier) {
        val dayWidth = maxWidth
        slots.forEachIndexed { slotIndex, slot ->
            val column = columns[slotIndex]
            val course = slot.course
            val session = slot.session
            // 算式走 courseSlot()，跟 JVM 单测用的是同一份实现。
            // ⚠️ 用的是**课时**的起止时间，不是课程的主时段镜像 ——
            // 一门课同天的第二个课时可能跟第一门课完全不在一个时段。
            val layout = courseSlot(session.startTime, session.endTime, firstStart, MINUTE_HEIGHT_DP)
            val topDp = layout.topDp.dp
            val heightDp = layout.heightDp.dp
            val courseColor = Color(course.color)
            // Phase 30 P6.3：停课 / 改期的视觉区分
            //
            // - **停课**：整块走灰色 + 名字划线 —— 那天不上，但**这块要留着**，
            //   用户要看得见「这节被停了」，而不是以为课表漏了一节课。
            // - **改期**：保留课程色，标一句「已改期」。
            val suspended = slot.status == CourseSlotStatus.SUSPENDED
            val barColor = if (suspended) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            } else {
                courseColor
            }
            val blockColor = if (suspended) {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            } else {
                courseColor.copy(alpha = 0.13f)
            }
            val statusLabel = slot.statusLabel()
            val presentation = timetableBlockPresentation(
                columnWidthDp = (dayWidth / column.total).value,
                heightDp = heightDp.value,
                allowMeta = showCourseMeta && statusLabel == null,
            )
            Box(
                modifier = Modifier
                    // Phase 31 第五批：宽度按分栏结果缩、横向偏移到自己那栏。
                    //
                    // 之前这里是 `.fillMaxWidth()` —— 每个块都满宽，
                    // 同时段的两门课后画的完全盖住先画的，被盖的那个点不到。
                    .width(dayWidth / column.total)
                    .offset(x = dayWidth * column.index / column.total)
                    .height(heightDp)
                    // Phase 26 修存量 bug：这里原来是 `.padding(top = topDp)`。
                    //
                    // Modifier 是从外到内依次作用的：`.height(heightDp)` 先把这一项的
                    // 高度定死成 h，紧接着的 `.padding(top = t)` 是在这 h **内部**再扣掉
                    // t 像素留给内边距 —— 子内容的可用高度变成 h - t。
                    // 于是排在后面的课（t 大）内容高度被压到 ≤ 0，整门课渲染不出来；
                    // 排在中间的课则被压扁。9:45 之后课程消失就是这么来的。
                    //
                    // `.offset(y = ...)` 不参与测量，只平移绘制位置，尺寸仍然是 heightDp。
                    .offset(y = topDp)
                    .padding(horizontal = 1.dp)
                    .clip(RoundedCornerShape(8.dp))
                    // 13% 淡底：课程色是用户自己挑的，可能很浅，
                    // 所以只用一点点色做底，文字走深色保证可读。
                    .background(blockColor)
                    // Phase 31 3.1：单击 = 进课程编辑页；**长按** = 停课 / 改期菜单。
                    //
                    // 为什么用 combinedClickable 而不是把菜单塞进单击：
                    // 单击是最高频的动作（「改一下这门课的时间」），不能被菜单抢走。
                    .combinedClickable(
                        onClick = { onCourseClick(course) },
                        onLongClickLabel = "停课或改期",
                        onLongClick = { menuSlot = slot },
                    ),
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // 左侧 3dp 实色条 —— 用内层 Box 画，不用 border()：
                    // border 会把四条边都描上，我们只要左边这一条。
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(barColor),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
                    ) {
                        if (presentation.titleMaxLines > 0) {
                            Text(
                                text = course.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (suspended) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                // 停课 → 划线
                                textDecoration = if (suspended) TextDecoration.LineThrough else null,
                                maxLines = presentation.titleMaxLines,
                            )
                        }
                        // Phase 30 P6.3：例外标注
                        //
                        // ⚠️ 网格的格子只有 60dp 宽、一节 45 分钟的课才 36dp 高 ——
                        // 塞不下三行。所以**例外块只画标注**，地点 / 教师让位。
                        if (statusLabel != null && presentation.titleMaxLines > 0) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        } else if (presentation.metaMode != TimetableBlockMetaMode.NONE) {
                            val sessionLocation = session.resolvedLocation(course.location)
                            val sessionTeacher = session.resolvedTeacher(course.teacher)
                            if (presentation.metaMode == TimetableBlockMetaMode.SEPARATE) {
                                if (sessionLocation.isNotBlank()) {
                                    Text(
                                        text = sessionLocation,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (sessionTeacher.isNotBlank()) {
                                    Text(
                                        text = sessionTeacher,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                val detail = listOf(sessionLocation, sessionTeacher)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                                if (detail.isNotBlank()) {
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                // Phase 31 3.1：停课 / 改期菜单
                //
                // 菜单挂在**这一块**上（Popup 独立窗口）—— 不受网格的横向 / 纵向滚动裁剪。
                CourseSlotExceptionMenu(
                    expanded = menuSlot == slot,
                    slot = slot,
                    onDismiss = { menuSlot = null },
                    onSuspend = { onSlotAction(slot, CourseSlotAction.SUSPEND) },
                    onMove = { onSlotAction(slot, CourseSlotAction.MOVE) },
                    onCancel = { onSlotAction(slot, CourseSlotAction.CANCEL) },
                )
            }
        }

        // ===== 当前时刻线（只在今天那一列）=====
        //
        // 2dp 横线 + 左端 8dp 圆点。用 `now` 固定语义色（#B45309），
        // 不跟主题色走 —— 「现在」是时间事实，不是品牌偏好。
        if (isToday && nowMinute in firstStart..lastEnd) {
            val nowTop = ((nowMinute - firstStart) * MINUTE_HEIGHT_DP).dp
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .offset(y = nowTop)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(nowInk),
                )
                Box(
                    modifier = Modifier
                        .offset(y = nowTop - 3.dp)
                        .size(8.dp)
                        .background(nowInk, CircleShape),
                )
            }
        }
    }
}
