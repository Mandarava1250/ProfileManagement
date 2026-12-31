package com.example.personalassistant.feature.timetable

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.personalassistant.R
import com.example.personalassistant.core.academic.SemesterDateResolver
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
import com.example.personalassistant.feature.timetable.presentation.components.TIMETABLE_DIVIDER_THICKNESS
import com.example.personalassistant.feature.timetable.presentation.components.TIMETABLE_HEADER_HEIGHT
import com.example.personalassistant.feature.timetable.presentation.components.TimetableGrid
import com.example.personalassistant.feature.timetable.presentation.components.TimetableWeekTimelineView
import com.example.personalassistant.feature.timetable.presentation.components.TodayCourseList
import com.example.personalassistant.navigation.Screen
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs

/** 整周网格“今日课程”抽屉收起时露出的标题条高度。 */
private val TODAY_COURSES_PEEK_HEIGHT = 56.dp

internal fun shouldExpandTodayCoursesDrawer(
    headerHeightPx: Int,
    listHeightPx: Int,
    halfHeightPx: Int,
): Boolean = listHeightPx > 0 && headerHeightPx + listHeightPx > halfHeightPx

/**
 * 课表主页
 *
 * ## Phase 26：双视图
 *
 * 原来只有「整周网格」一个视图。现在拆成两个标签：
 *
 * - **时间线**：七天并列的宽列画布，表头与课程列共用滚动位置；画布内平移日期，画布外切周
 * - **整周网格**：7 列自适应屏宽，看一周的分布与空档（`TimetableGrid`）
 *
 * 整周网格下方用可上拉的「今日课程」抽屉承载竖排列表。默认收起为标题条；
 * 上拉后内容超过半屏时可拉到全屏，内容较少时展开到半屏，避免频繁误触。
 *
 * ## 周切换手势
 *
 * 整周网格的水平滑动用于切换周；时间线只在画布外切换周，画布内用于平移七天。
 * 首周与末周给出边界提示，不切出学期。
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
    val snackbarHostState = remember { SnackbarHostState() }
    // Phase 30 P8：分享课表 —— 文本由 VM 产出，这里只负责递到系统分享面板
    val shareText by viewModel.shareText.collectAsStateWithLifecycle()
    // Phase 30 P8：复制课表到剪贴板
    val clipboardText by viewModel.clipboardText.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bottomSheetState = rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(
            initialValue = SheetValue.PartiallyExpanded,
            skipHiddenState = true,
        ),
    )
    val gridSheetExpanded = bottomSheetState.bottomSheetState.currentValue == SheetValue.Expanded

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
    val swipeThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val weekSwipeModifier = Modifier.pointerInput(
        state.currentWeekNumber,
        state.totalWeeks,
    ) {
        if (state.totalWeeks <= 0) return@pointerInput
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onDragCancel = { totalDrag = 0f },
            onHorizontalDrag = { change, dragAmount ->
                totalDrag += dragAmount
                change.consume()
            },
            onDragEnd = {
                if (abs(totalDrag) >= swipeThresholdPx) {
                    val target = state.currentWeekNumber + if (totalDrag < 0f) 1 else -1
                    when {
                        target < 1 -> scope.launch {
                            snackbarHostState.showSnackbar("已是第 1 周")
                        }
                        target > state.totalWeeks -> scope.launch {
                            snackbarHostState.showSnackbar("已是本学期最后一周")
                        }
                        else -> viewModel.selectWeek(target)
                    }
                }
                totalDrag = 0f
            },
        )
    }

    Scaffold(
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().then(weekSwipeModifier)) {
                BigTitleHeader(
                    title = stringResource(R.string.tab_timetable),
                    subtitleContent = {
                        Text(
                            text = subtitle,
                            style = AppPageSubtitle,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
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
            if (!(viewType == TimetableViewType.WEEK_GRID && gridSheetExpanded)) AppFab(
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
                modifier = if (viewType == TimetableViewType.WEEK_GRID) {
                    // 抽屉默认收起为 56dp 的“今日课程”标题条，按钮停在标题条上方；
                    // 展开时按钮隐藏（见上方判断）。
                    Modifier.offset(y = -TODAY_COURSES_PEEK_HEIGHT)
                } else {
                    Modifier
                },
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

            // 按课时所在的星期分组（Phase 28：一个课时一块）：
            // 课时列表没变时分组结果也不会变，缓存住，
            // 免得每次重组都重建 7 组 filter + 7 个新 List
            val slotsByDay: Map<Int, List<CourseSlot>> = remember(state.slots) {
                (1..7).associateWith { day ->
                    state.slots.filter { it.session.dayOfWeek == day }
                }
            }

            val currentWeekStart = remember(state.currentSemester?.startDate, state.currentWeekNumber) {
                state.currentSemester?.let { semester ->
                    SemesterDateResolver.toLocalDate(semester.startDate)
                        .plusWeeks((state.currentWeekNumber - 1).coerceAtLeast(0).toLong())
                } ?: LocalDate.now().minusDays((LocalDate.now().dayOfWeek.value - 1).toLong())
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
                    TimetableWeekTimelineView(
                        slotsByDay = slotsByDay,
                        onCourseClick = { course ->
                            navController.navigate(Screen.EditCourse.build(course.id))
                        },
                        onSlotAction = handleSlotAction,
                        weekStart = currentWeekStart,
                        timeSlotSchedule = state.timeSlotSchedule,
                        currentDayOfWeek = todayDayOfWeek.takeIf { state.isCurrentWeek },
                        modifier = Modifier.fillMaxSize(),
                        outsideSwipeModifier = weekSwipeModifier,
                    )
                }

                TimetableViewType.WEEK_GRID -> {
                    val todaySlots = slotsByDay[todayDayOfWeek].orEmpty()
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val density = LocalDensity.current
                        val halfHeight = maxHeight / 2f
                        var headerHeightPx by remember { mutableStateOf(0) }
                        var listHeightPx by remember { mutableStateOf(0) }
                        val halfHeightPx = with(density) { halfHeight.roundToPx() }
                        val sheetCanExpand = shouldExpandTodayCoursesDrawer(
                            headerHeightPx = headerHeightPx,
                            listHeightPx = listHeightPx,
                            halfHeightPx = halfHeightPx,
                        )
                        val sheetContentHeight = if (sheetCanExpand) maxHeight else halfHeight

                        BottomSheetScaffold(
                            scaffoldState = bottomSheetState,
                            modifier = Modifier.fillMaxSize(),
                            // 默认只露出“今日课程”标题条（收起态）；上拉后展开到
                            // 半屏（内容装得下）或全屏（内容超过半屏）。
                            sheetPeekHeight = TODAY_COURSES_PEEK_HEIGHT,
                            sheetSwipeEnabled = sheetCanExpand || todaySlots.isNotEmpty(),
                            sheetContent = {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(sheetContentHeight),
                                ) {
                                    SectionLabel(
                                        title = "今日课程",
                                        modifier = Modifier.onSizeChanged { headerHeightPx = it.height },
                                    )
                                    TodayCourseList(
                                        slots = todaySlots,
                                        showNowMarker = state.isCurrentWeek,
                                        timeSlotSchedule = state.timeSlotSchedule,
                                        onCourseClick = { course ->
                                            navController.navigate(Screen.EditCourse.build(course.id))
                                        },
                                        onSlotAction = handleSlotAction,
                                        modifier = Modifier.fillMaxWidth().weight(1f),
                                        onNaturalHeightChanged = { listHeightPx = it },
                                    )
                                }
                            },
                        ) { innerPadding ->
                            // 用 BottomSheetScaffold 实际给出的底部内边距计算网格可视高：
                            // 抽屉收起后底部内边距立刻变小，原先被抽屉覆盖的网格行
                            // 会重新进入可视区域（并保持纵向可滚动）。
                            val gridViewportHeight = maxOf(
                                160.dp,
                                maxHeight - innerPadding.calculateBottomPadding() -
                                    TIMETABLE_HEADER_HEIGHT - TIMETABLE_DIVIDER_THICKNESS,
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                                    .then(weekSwipeModifier),
                            ) {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(Modifier.width(TIMETABLE_AXIS_WIDTH))
                                    DayHeaderRow(
                                        weekStart = currentWeekStart,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                HorizontalDivider(thickness = TIMETABLE_DIVIDER_THICKNESS)
                                TimetableGrid(
                                    slotsByDay = slotsByDay,
                                    onCourseClick = { course ->
                                        navController.navigate(Screen.EditCourse.build(course.id))
                                    },
                                    timeSlotSchedule = state.timeSlotSchedule,
                                    onSlotAction = handleSlotAction,
                                    currentDayOfWeek = todayDayOfWeek.takeIf { state.isCurrentWeek },
                                    viewportHeight = gridViewportHeight,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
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
