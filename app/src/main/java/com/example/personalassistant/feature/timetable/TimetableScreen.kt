package com.example.personalassistant.feature.timetable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.personalassistant.R
import com.example.personalassistant.core.share.ShareChoiceDialog
import com.example.personalassistant.core.share.ShareLauncher
import com.example.personalassistant.core.ui.components.BigTitleHeader
import com.example.personalassistant.core.ui.components.AppFab
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.core.ui.components.EmptyState
import com.example.personalassistant.core.ui.components.SectionLabel
import com.example.personalassistant.core.ui.components.UnderlineTabs
import com.example.personalassistant.core.ui.theme.AppPageSubtitle
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.feature.timetable.presentation.CourseSlot
import com.example.personalassistant.feature.timetable.presentation.TimetableViewModel
import com.example.personalassistant.feature.timetable.presentation.TimetableViewType
import com.example.personalassistant.feature.timetable.presentation.components.CourseSlotAction
import com.example.personalassistant.feature.timetable.presentation.components.DayHeaderRow
import com.example.personalassistant.feature.timetable.presentation.components.MoveSessionDialog
import com.example.personalassistant.feature.timetable.presentation.components.MoveSessionTarget
import com.example.personalassistant.feature.timetable.presentation.components.SemesterCreateDialog
import com.example.personalassistant.feature.timetable.presentation.components.SemesterDropdownMenu
import com.example.personalassistant.feature.timetable.presentation.components.TIMETABLE_AXIS_WIDTH
import com.example.personalassistant.feature.timetable.presentation.components.TimetableGrid
import com.example.personalassistant.feature.timetable.presentation.components.TimetableTimelineView
import com.example.personalassistant.feature.timetable.presentation.components.WeekHeaderRow
import com.example.personalassistant.navigation.Screen
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 课表主页
 *
 * ## Phase 26：双视图
 *
 * 原来只有「整周网格」一个视图。现在拆成两个标签：
 *
 * - **时间线**：一天一列到底，课程名 / 地点 / 教师都读得全（`TimetableTimelineView`）
 * - **整周网格**：7 列横滑，看一周的分布与空档（`TimetableGrid`）
 *
 * 整周网格下面还挂一段「今日课程」竖排列表 —— 网格那张图看的是分布，
 * 真要确认「今天几点在哪上课」，竖排列表才读得舒服。
 *
 * ## 横向滚动为什么表头和网格共用一个 ScrollState
 *
 * 网格是 7 列 × 60dp 固定宽（合计 420dp，比屏幕宽），表头也是 7 × 60dp。
 * 两者必须共用同一个 `ScrollState`，否则滑网格时星期标签停在原地，对不上。
 *
 * @see com.example.personalassistant.feature.timetable.presentation.components.TimetableGrid
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    navController: NavHostController,
    viewModel: TimetableViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Phase 26：视图类型与时间线选中的星期（都是独立 StateFlow）
    val viewType by viewModel.viewType.collectAsStateWithLifecycle()
    val selectedDay by viewModel.selectedDay.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // Phase 30 P8：分享课表 —— 文本由 VM 产出，这里只负责递到系统分享面板
    val shareText by viewModel.shareText.collectAsStateWithLifecycle()
    // Phase 30 P8：复制课表到剪贴板
    val clipboardText by viewModel.clipboardText.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Phase 30 P8：「分享课表」的选择框（分享给其他应用 / 复制到剪贴板）
    var showShareDialog by remember { mutableStateOf(false) }

    // 学期创建对话框状态。无学期时"点 +"会进这里；有学期时 SemesterSelector 菜单底部也能触发新学期。
    var showCreateSemester by remember { mutableStateOf(false) }

    // Phase 30 P6.4：「生成日历事件」的模式选择框
    // （增量 = 跳过已存在的；覆盖 = 先删后建 —— 两种模式后果差很多，不能替用户默认）
    var showGenerateEventDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    // Phase 31 3.1：「改期到…」的目标（null = 没在改期）
    //
    // 为什么存**整份目标**而不是一个 courseId：
    // 对话框要显示「原定日期 + 课程名」，这两个都得现取 —— 存下来省一次查。
    var moveTarget by remember { mutableStateOf<MoveSessionTarget?>(null) }

    // 表头与网格共用的横向滚动状态
    val hScroll = rememberScrollState()

    LaunchedEffect(state.errorMessage) {
        val msg = state.errorMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    // Phase 30 P8：收到课表文本 → 拉起系统分享面板
    //
    // 消费完立刻 clearShareText —— 否则旋转屏幕时这条信号还在，会重新弹一次面板。
    LaunchedEffect(shareText) {
        val text = shareText ?: return@LaunchedEffect
        runCatching {
            ShareLauncher.shareText(
                context = context,
                text = text,
                subject = context.getString(R.string.share_subject_timetable),
                chooserTitle = context.getString(R.string.share_chooser_title),
            )
        }.onFailure {
            viewModel.reportShareFailure(
                context.getString(R.string.share_failed, it.message ?: "未知错误")
            )
        }
        viewModel.clearShareText()
    }

    // Phase 30 P8：收到要复制的课表文本 → 复制到剪贴板 + Snackbar 提示
    //
    // 顺序很重要：**先清信号，再弹 Snackbar**。
    // Snackbar 的 showSnackbar 是挂起函数，如果它挂在 clipboardText 这个 key 上，
    // 复制完一清信号就会把协程取消掉，Snackbar 根本来不及显示。
    // 放到 scope.launch 里就跟 key 解绑了。
    LaunchedEffect(clipboardText) {
        val text = clipboardText ?: return@LaunchedEffect
        ShareLauncher.copyToClipboard(
            context = context,
            label = context.getString(R.string.share_clip_label_timetable),
            text = text,
        )
        viewModel.clearClipboardText()
        scope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.share_copied))
        }
    }

    // 副标题：第 N 周 · 本周 N 节（学期在下面的属性行）
    val subtitle = buildString {
        append("第 ${state.currentWeekNumber} 周")
        if (state.activeSlotCount > 0) {
            append(" · 本周 ${state.activeSlotCount} 节")
        }
    }

    var semesterMenuOpen by remember { mutableStateOf(false) }
    var weekMenuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Column {
                BigTitleHeader(
                    title = stringResource(R.string.tab_timetable),
                    subtitleContent = {
                        Box {
                            Text(
                                text = subtitle,
                                style = AppPageSubtitle,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier
                                    .clickable { weekMenuOpen = true }
                                    .padding(vertical = 2.dp),
                            )
                            DropdownMenu(
                                expanded = weekMenuOpen,
                                onDismissRequest = { weekMenuOpen = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("上一周") },
                                    onClick = {
                                        weekMenuOpen = false
                                        viewModel.selectWeek(state.currentWeekNumber - 1)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("下一周") },
                                    onClick = {
                                        weekMenuOpen = false
                                        viewModel.selectWeek(state.currentWeekNumber + 1)
                                    },
                                )
                                if (!state.isCurrentWeek) {
                                    DropdownMenuItem(
                                        text = { Text("回到本周") },
                                        onClick = {
                                            weekMenuOpen = false
                                            viewModel.jumpToCurrentWeek()
                                        },
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { navController.navigate(Screen.GlobalSearch.route) }) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "搜索",
                            )
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "更多",
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("课表设置") },
                                    onClick = {
                                        showMoreMenu = false
                                        navController.navigate(Screen.TimetableSettings.route)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.timetable_action_import)) },
                                    onClick = {
                                        showMoreMenu = false
                                        navController.navigate(Screen.TickTickImport.route)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("生成日历事件") },
                                    onClick = {
                                        showMoreMenu = false
                                        showGenerateEventDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.share_timetable)) },
                                    onClick = {
                                        showMoreMenu = false
                                        showShareDialog = true
                                    },
                                )
                            }
                        }
                    },
                )

                // v3：学期属性行（点开同一个学期菜单）
                Box(modifier = Modifier.fillMaxWidth()) {
                    GroupEntryRow(
                        title = "学期",
                        value = state.currentSemester?.name ?: "未选学期",
                        valueMuted = state.currentSemester == null,
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = { semesterMenuOpen = true },
                    )
                    SemesterDropdownMenu(
                        expanded = semesterMenuOpen,
                        semesters = state.semesters,
                        current = state.currentSemester,
                        onSelect = { viewModel.switchSemester(it) },
                        onRequestCreate = { showCreateSemester = true },
                        onDismissRequest = { semesterMenuOpen = false },
                    )
                }

                // 双视图切换
                UnderlineTabs(
                    tabs = TimetableViewType.ordered.map { it.label },
                    selectedIndex = TimetableViewType.ordered.indexOf(viewType).coerceAtLeast(0),
                    onSelect = { index -> viewModel.setViewType(TimetableViewType.ordered[index]) },
                    modifier = Modifier.padding(horizontal = AppSpacing.md),
                )
            }
        },
        floatingActionButton = {
            // 学期为空时按 + 不进 EditCourse（没学期 → 课程建出来观察流也查不到，等于白建），
            // 强制走学期创建流程；有学期才进课程编辑。
            AppFab(
                onClick = {
                    if (state.semesters.isEmpty()) {
                        showCreateSemester = true
                    } else {
                        navController.navigate(Screen.EditCourse.build())
                    }
                },
                contentDescription = if (state.semesters.isEmpty())
                    "新建学期"
                else stringResource(R.string.timetable_add_course),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.semesters.isEmpty()) {
                EmptySemesterHint(
                    onCreateSemester = { showCreateSemester = true },
                )
                return@Column
            }

            // v3 时间线只用日期条；周切换收进副标题下拉，周网格仍保留周导航头
            if (viewType != TimetableViewType.TIMELINE) {
                WeekHeaderRow(
                    weekNumber = state.currentWeekNumber,
                    isCurrentWeek = state.isCurrentWeek,
                    onPrevWeek = { viewModel.selectWeek(state.currentWeekNumber - 1) },
                    onNextWeek = { viewModel.selectWeek(state.currentWeekNumber + 1) },
                    onJumpToCurrent = { viewModel.jumpToCurrentWeek() },
                )
            }

            // 按课时所在的星期分组（Phase 28：一个课时一块）：
            // 课时列表没变时分组结果也不会变，缓存住，
            // 免得每次重组都重建 7 组 filter + 7 个新 List
            val slotsByDay: Map<Int, List<CourseSlot>> = remember(state.slots) {
                (1..7).associateWith { day ->
                    state.slots.filter { it.session.dayOfWeek == day }
                }
            }

            // 本周起点：应用存活期间保持不变 —— remember 一次即可，
            // 免得每次重组都取两次当前时间再算一遍周偏移
            val currentWeekStart = remember {
                LocalDate.now().minusDays(((LocalDate.now().dayOfWeek.value - 1).toLong()))
            }
            val todayDayOfWeek = remember { LocalDate.now().dayOfWeek.value }

            // Phase 31 3.1：长按课块 → 停课 / 改期 / 取消例外
            //
            // 网格与时间线共用这一个处理器 —— 两边的语义必须一致，
            // 不然用户在网格看到的效果跟时间线里不一样会懵。
            //
            // 「锚在哪天」用 [CourseSlot.exceptionAnchorDate]：挪过来的那一节
            // 锚在**原定日期**，不是它显示的那天 —— 记错那天就记到别的行上了。
            val handleSlotAction: (CourseSlot, CourseSlotAction) -> Unit = { slot, action ->
                val anchorDate = slot.exceptionAnchorDate ?: slot.date
                when (action) {
                    CourseSlotAction.SUSPEND -> {
                        if (anchorDate != null) {
                            viewModel.suspendSession(slot.course.id, anchorDate)
                        }
                    }
                    CourseSlotAction.MOVE -> {
                        if (anchorDate != null) {
                            moveTarget = MoveSessionTarget(
                                courseId = slot.course.id,
                                courseName = slot.course.name,
                                originalDate = anchorDate,
                                originalStartMinute = slot.session.startTime,
                                originalEndMinute = slot.session.endTime,
                            )
                        }
                    }
                    CourseSlotAction.CANCEL -> {
                        // 取消的是**那条例外记录** —— 块上已经带着它的 id，直接删。
                        slot.exceptionId?.let { viewModel.cancelException(it) }
                    }
                }
            }

            when (viewType) {
                TimetableViewType.TIMELINE -> {
                    TimetableTimelineView(
                        slotsByDay = slotsByDay,
                        selectedDay = selectedDay,
                        onSelectDay = { viewModel.selectDay(it) },
                        onCourseClick = { course ->
                            navController.navigate(Screen.EditCourse.build(course.id))
                        },
                        onSlotAction = handleSlotAction,
                        weekStart = currentWeekStart,
                        timeSlotSchedule = state.timeSlotSchedule,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                TimetableViewType.WEEK_GRID -> {
                    // 周几表头必须与下方网格的列严格对齐：
                    // 左边补一个等宽 Spacer（时间轴不随横向滚动），
                    // 右边 7 列与网格共用同一个 horizontalScroll。
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.width(TIMETABLE_AXIS_WIDTH))
                        Row(modifier = Modifier.horizontalScroll(hScroll)) {
                            DayHeaderRow(weekStart = currentWeekStart)
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp)

                    TimetableGrid(
                        slotsByDay = slotsByDay,
                        onCourseClick = { course ->
                            navController.navigate(Screen.EditCourse.build(course.id))
                        },
                        timeSlotSchedule = state.timeSlotSchedule,
                        onSlotAction = handleSlotAction,
                        currentDayOfWeek = todayDayOfWeek,
                        hScrollState = hScroll,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // 网格看的是分布，「今天几点在哪上课」还得靠竖排列表读
                    SectionLabel(title = "今日课程")
                    TimetableTimelineView(
                        slotsByDay = slotsByDay,
                        selectedDay = todayDayOfWeek,
                        onSelectDay = { },
                        onCourseClick = { course ->
                            navController.navigate(Screen.EditCourse.build(course.id))
                        },
                        onSlotAction = handleSlotAction,
                        weekStart = currentWeekStart,
                        timeSlotSchedule = state.timeSlotSchedule,
                        showDateStrip = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    // 学期创建对话框（弹窗式 + FAB 入口共用）。
    // 成功创建后 VM 会写入数据库并 switchSemester，state.semesters 状态自动刷新，
    // empty-state 分支会因为学期非空而被跳过。
    if (showCreateSemester) {
        SemesterCreateDialog(
            onDismiss = { showCreateSemester = false },
            onConfirm = { name, start, end ->
                viewModel.addSemester(name, start, end, makeCurrent = true)
                showCreateSemester = false
            },
        )
    }

    // Phase 30 P6.4：「生成日历事件」的模式选择框。
    // 与 SemesterCreateDialog 平级 —— 弹窗自己开窗口，不塞进 Scaffold 的内容区。
    if (showGenerateEventDialog) {
        GenerateEventModeDialog(
            onDismiss = { showGenerateEventDialog = false },
            onIncremental = {
                showGenerateEventDialog = false
                viewModel.generateCalendarEvents(overwrite = false)
            },
            onOverwrite = {
                showGenerateEventDialog = false
                viewModel.generateCalendarEvents(overwrite = true)
            },
        )
    }

    // Phase 31 3.1：「改期到…」对话框
    //
    // 与其它对话框平级 —— 自己开窗口，不塞进 Scaffold 的内容区。
    //
    // 确认后写一条 MOVED 例外：`(courseId, 原定日期)` 是唯一键，
    // 所以对已经存在的例外再改期是**替换**而不是新增 —— 用户改主意是常事。
    moveTarget?.let { target ->
        MoveSessionDialog(
            target = target,
            onConfirm = { movedToDate, startMinute, endMinute ->
                viewModel.moveSession(
                    courseId = target.courseId,
                    date = target.originalDate,
                    movedToDate = movedToDate,
                    movedStartTime = startMinute,
                    movedEndTime = endMinute,
                )
                moveTarget = null
            },
            onDismiss = { moveTarget = null },
        )
    }

    // Phase 30 P8：「分享课表」的方式选择框（分享 / 复制）。
    // 同样跟 SemesterCreateDialog 平级 —— 自己开窗口。
    if (showShareDialog) {
        ShareChoiceDialog(
            title = stringResource(R.string.share_dialog_title_timetable),
            description = stringResource(R.string.share_dialog_desc_timetable),
            shareLabel = stringResource(R.string.share_to_apps),
            shareDescription = stringResource(R.string.share_to_apps_desc),
            copyLabel = stringResource(R.string.copy_to_clipboard),
            copyDescription = stringResource(R.string.copy_to_clipboard_desc),
            onShare = {
                showShareDialog = false
                viewModel.shareTimetable()
            },
            onCopy = {
                showShareDialog = false
                viewModel.copyTimetableToClipboard()
            },
            onDismiss = { showShareDialog = false },
        )
    }
}

/**
 * Phase 30 P6.4：选生成模式（增量 / 覆盖）
 *
 * ## 为什么一定要问
 *
 * 两种模式的**后果差很多**，不能替用户默认：
 * - **增量**：只补没有的，已存在的跳过 —— 点了不会破坏任何东西
 * - **覆盖**：先删掉这些课已有的事件，再按现在的课表重建 ——
 *   课表改过（加了一节课时 / 改了时间）时只有它能反映出来，但它会**删掉旧事件**
 *
 * 之前试过「点 = 增量、长按 = 覆盖」，但这版 Material3 的 IconButton 没有
 * `onLongClick` 重载，用 `combinedClickable` 硬凑的话这颗按钮的触控区 / 涟漪
 * 跟旁边两颗 IconButton 不一致 —— 顶栏三个按钮长得不一样，看着就是 bug。
 * 所以改成显式的对话框：让用户看得见自己在选什么。
 */
@Composable
private fun GenerateEventModeDialog(
    onDismiss: () -> Unit,
    onIncremental: () -> Unit,
    onOverwrite: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("生成日历事件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "把当前学期的课写进日历。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                // 两个模式各占一行：标题 + 一句说明
                // （说明写在标题下面 —— 光看「增量生成」四个字，用户猜不出差别在哪）
                TextButton(
                    onClick = onIncremental,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text("增量生成", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "跳过已经存在的事件，只补没有的",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextButton(
                    onClick = onOverwrite,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text("覆盖生成", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "先删掉这些课已有的事件，再按现在的课表重建",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun EmptySemesterHint(onCreateSemester: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(
            illustration = R.drawable.ic_empty_timetable,
            title = stringResource(R.string.empty_timetable_title),
            description = stringResource(R.string.empty_timetable_desc),
            action = {
                androidx.compose.material3.Button(onClick = onCreateSemester) {
                    Text(stringResource(R.string.timetable_create_semester))
                }
            },
        )
    }
}
