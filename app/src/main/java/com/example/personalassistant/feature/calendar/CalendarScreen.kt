package com.example.personalassistant.feature.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.BigTitleHeader
import com.example.personalassistant.core.ui.components.CanvasSurface
import com.example.personalassistant.core.ui.components.NewTaskFab
import com.example.personalassistant.core.ui.components.UnderlineTabs
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItemKind
import com.example.personalassistant.feature.calendar.presentation.CalendarScreenMode
import com.example.personalassistant.feature.calendar.presentation.CalendarViewModel
import com.example.personalassistant.feature.calendar.presentation.components.AgendaDay
import com.example.personalassistant.feature.calendar.presentation.components.AgendaKind
import com.example.personalassistant.feature.calendar.presentation.components.AgendaStream
import com.example.personalassistant.feature.calendar.presentation.components.CalendarDisplaySettingsSheet
import com.example.personalassistant.feature.calendar.presentation.components.DayCalendarView
import com.example.personalassistant.feature.calendar.presentation.components.EditEventSheet
import com.example.personalassistant.feature.calendar.presentation.components.HabitCheckInSheet
import com.example.personalassistant.feature.calendar.presentation.components.MonthCalendarGrid
import com.example.personalassistant.feature.calendar.presentation.components.MonthDayDetailSheet
import com.example.personalassistant.feature.calendar.presentation.components.MonthPickerSheet
import com.example.personalassistant.feature.calendar.presentation.components.TaskTimeRangeSheet
import com.example.personalassistant.feature.calendar.presentation.components.WeekCalendarView
import com.example.personalassistant.feature.calendar.presentation.components.buildAgendaDay
import com.example.personalassistant.feature.task.presentation.edit.TaskEditScreen
import com.example.personalassistant.feature.task.presentation.edit.TaskEditViewModel
import com.example.personalassistant.navigation.Screen
import com.example.personalassistant.navigation.navigateToTab
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * 日历页（Phase 27）。
 *
 * ## 三视图
 *
 * - **日** —— 日历日视图（时间轴 + 今日课程 + 预算横条）+ 选中日的日程流
 * - **周** —— 周日历 + 工作日日程流（周一~周五）+ 休息日日程流（周六日）
 * - **月** —— 月日历网格 + 选中日的标签列表
 *
 * 每种视图都是**组件在上、列表在下**。视图切换是标题下方的下划线标签，
 * 顺序 日 → 周 → 月，每种都有独立路由（收在 [Screen.CalendarGraph] 嵌套图里）。
 *
 * @param mode 这一屏显示哪种视图，由路由决定
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    navController: NavHostController,
    mode: CalendarScreenMode = CalendarScreenMode.DAY,
    viewModel: CalendarViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedDate by viewModel.selectedDate.collectAsStateWithLifecycle()
    val selectedDayDetail by viewModel.selectedDayDetail.collectAsStateWithLifecycle()
    val dayAgendaDays by viewModel.dayAgendaDays.collectAsStateWithLifecycle()
    val weekAgendaDays by viewModel.weekAgendaDays.collectAsStateWithLifecycle()
    val editingState by viewModel.editingState.collectAsStateWithLifecycle()
    val editorError by viewModel.editorError.collectAsStateWithLifecycle()
    val eventCategories by viewModel.eventCategories.collectAsStateWithLifecycle()
    val showCategoryManager by viewModel.showCategoryManager.collectAsStateWithLifecycle()
    val categoryManagerError by viewModel.categoryManagerError.collectAsStateWithLifecycle()
    val weekTimeline by viewModel.weekTimeline.collectAsStateWithLifecycle()
    val displayPreferences by viewModel.displayPreferences.collectAsStateWithLifecycle()
    val dayConflicts by viewModel.dayConflicts.collectAsStateWithLifecycle()
    val editingTaskTimeRange by viewModel.editingTaskTimeRange.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshToday()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.refreshToday()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 路由变了就把 VM 切到对应视图
    LaunchedEffect(mode) { viewModel.applyMode(mode) }

    LaunchedEffect(editorError) {
        editorError?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    var showMonthPicker by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showMonthDetail by remember { mutableStateOf(false) }
    var showDisplaySettings by remember { mutableStateOf(false) }
    var showHabitCheckInSheet by remember { mutableStateOf(false) }
    var showNewTaskSheet by remember { mutableStateOf(false) }
    var newTaskSession by remember { mutableStateOf(0) }

    if (showMonthPicker) {
        MonthPickerSheet(
            currentYearMonth = uiState.yearMonth,
            onPick = { year, month ->
                viewModel.goToYearMonth(year, month)
                showMonthPicker = false
            },
            onDismiss = { showMonthPicker = false },
        )
    }

    if (showDisplaySettings) {
        CalendarDisplaySettingsSheet(
            preferences = displayPreferences,
            onShowCoursesChange = viewModel::setShowCourses,
            onShowTasksChange = viewModel::setShowTasks,
            onShowCompletedChange = viewModel::setShowCompleted,
            onShowHabitsChange = viewModel::setShowHabits,
            onDismiss = { showDisplaySettings = false },
        )
    }

    editingTaskTimeRange?.let { task ->
        TaskTimeRangeSheet(
            task = task,
            defaultDayStart = selectedDate ?: DateUtils.todayStartMillis(),
            onSave = { startAt, endAt -> viewModel.saveTaskTimeRange(task.id, startAt, endAt) },
            onClear = { viewModel.saveTaskTimeRange(task.id, null, null) },
            onDismiss = { viewModel.clearTaskTimeRangeEditor() },
        )
    }

    if (showHabitCheckInSheet) {
        val targetDate = selectedDate ?: DateUtils.todayStartMillis()
        HabitCheckInSheet(
            date = targetDate,
            habits = selectedDayDetail?.habits.orEmpty(),
            onCheckIn = { habitId, delta -> viewModel.checkInHabit(habitId, targetDate, delta) },
            onDismiss = { showHabitCheckInSheet = false },
        )
    }

    val itemCount = when (mode) {
        CalendarScreenMode.DAY -> dayAgendaDays.sumOf { it.items.size }
        CalendarScreenMode.WEEK -> weekAgendaDays.sumOf { it.items.size }
        CalendarScreenMode.MONTH ->
            uiState.monthCells.filter { it.isCurrentMonth }.sumOf { it.totalCount }
    }
    val todayStart = DateUtils.todayStartMillis()
    val selectedDayIsToday = selectedDate == todayStart
    val selectedWeekContainsToday = selectedDate?.let { date ->
        val (weekStart, weekEndExclusive) = CalendarViewModel.computeWeekRange(date)
        todayStart in weekStart until weekEndExclusive
    } == true
    val monthAgendaDay = remember(selectedDate, selectedDayDetail) {
        selectedDayDetail
            ?.takeIf { it.date == selectedDate }
            ?.let(::buildAgendaDay)
    }
    val headerDate = selectedDate ?: todayStart
    val headerLocalDate = Instant.ofEpochMilli(headerDate).atZone(ZoneId.systemDefault()).toLocalDate()
    val headerTitle = if (mode == CalendarScreenMode.DAY) {
        headerLocalDate.format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA))
    } else {
        monthTitle(uiState.yearMonth)
    }
    val headerWeekday = headerLocalDate.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)
    val subtitle = when (mode) {
        CalendarScreenMode.DAY -> "$headerWeekday · " +
            (if (selectedDayIsToday) "今天" else "当日") + " $itemCount 项安排"
        CalendarScreenMode.WEEK -> (if (selectedWeekContainsToday) "本周" else "该周") + " $itemCount 项安排"
        CalendarScreenMode.MONTH -> "本月 ${itemCount} 项安排"
    }

    Scaffold(
        topBar = {
            Column {
                BigTitleHeader(
                    title = headerTitle,
                    subtitle = subtitle,
                    actions = {
                        IconButton(onClick = { viewModel.goToCurrent() }) {
                            Icon(Icons.Rounded.Today, contentDescription = "回到今天")
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("上一个") },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.goToPrevious()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("下一个") },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.goToNext()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("显示设置") },
                                    onClick = {
                                        showMoreMenu = false
                                        showDisplaySettings = true
                                    },
                                )
                                if (mode == CalendarScreenMode.DAY) {
                                    DropdownMenuItem(
                                        text = { Text("今日零钱池") },
                                        onClick = {
                                            showMoreMenu = false
                                            navController.navigateToTab(Screen.Finance.route)
                                        },
                                    )
                                }
                                if (mode == CalendarScreenMode.MONTH) {
                                    DropdownMenuItem(
                                        text = { Text("选择月份") },
                                        onClick = {
                                            showMoreMenu = false
                                            showMonthPicker = true
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                // 视图切换：标题组件下方的下划线标签，顺序 日 → 周 → 月
                UnderlineTabs(
                    tabs = CalendarScreenMode.entries.map { it.label },
                    selectedIndex = mode.ordinal,
                    onSelect = { index ->
                        val target = CalendarScreenMode.entries[index]
                        if (target != mode) {
                            // 切视图：保留栈底的「日」视图，返回键能回到它，不会弹空
                            navController.navigate(routeOf(target)) {
                                popUpTo(Screen.CalendarDay.route) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    },
                    modifier = Modifier.padding(horizontal = AppSpacing.md),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            NewTaskFab(
                onClick = {
                    newTaskSession++
                    showNewTaskSheet = true
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (mode) {
                // 日：日历日视图在上，选中日日程流在下
                CalendarScreenMode.DAY -> {
                    val anchor = selectedDate
                    if (anchor != null) {
                        DayCalendarView(
                            date = anchor,
                            dayDetail = selectedDayDetail,
                            modifier = Modifier.fillMaxSize(),
                            onToggleTask = { task, done -> viewModel.toggleTask(task, done) },
                            onTaskClick = { task ->
                                navController.navigate(Screen.DetailTask.build(task.id))
                            },
                            onCourseClick = { course ->
                                navController.navigate(Screen.EditCourse.build(course.id))
                            },
                            onEventClick = { event -> viewModel.startEditEvent(event) },
                            onTaskTimeRangeClick = { task -> viewModel.startEditTaskTimeRange(task) },
                            conflicts = dayConflicts,
                            onHabitCheckIn = { habitId, delta ->
                                viewModel.checkInHabit(habitId, anchor, delta)
                            },
                        )
                    } else {
                        EmptyViewPlaceholder(text = "请回到今天")
                    }
                }

                // 周：星期头部固定，只有时间轴滚动，避免日期头部被一起卷走。
                CalendarScreenMode.WEEK -> {
                    // 时间轴独立滚动，星期与日期头部保持固定可见。
                    CanvasSurface(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp)
                            .padding(top = 2.dp, bottom = 84.dp),
                    ) {
                        WeekCalendarView(
                            timeline = weekTimeline,
                            selectedDate = selectedDate,
                            onDateClick = viewModel::onDateClick,
                            onTaskClick = { task ->
                                navController.navigate(Screen.DetailTask.build(task.id))
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // 月：月日历网格在上，选中日标签列表在下
                CalendarScreenMode.MONTH -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        CanvasSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(552.dp)
                                .padding(horizontal = 12.dp)
                                .padding(top = 2.dp),
                        ) {
                            MonthCalendarGrid(
                                cells = uiState.monthCells,
                                selectedDate = selectedDate,
                                onDateClick = { date ->
                                    viewModel.onDateClick(date)
                                    showMonthDetail = true
                                },
                                lunarLabels = uiState.monthLunarLabels,
                                onItemClick = { date, item ->
                                    when (item.kind) {
                                        CalendarMonthItemKind.TASK ->
                                            navController.navigate(Screen.DetailTask.build(item.sourceId))
                                        CalendarMonthItemKind.COURSE ->
                                            navController.navigate(Screen.EditCourse.build(item.sourceId))
                                        CalendarMonthItemKind.HABIT -> {
                                            viewModel.onDateClick(date)
                                            showHabitCheckInSheet = true
                                        }
                                        CalendarMonthItemKind.EVENT -> {
                                            viewModel.onDateClick(date)
                                            showMonthDetail = true
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (monthAgendaDay != null && monthAgendaDay.items.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            CanvasSurface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                fillContent = false,
                            ) {
                                AgendaStream(
                                    days = listOf(monthAgendaDay),
                                    lazy = false,
                                    onItemClick = { item ->
                                        openAgendaItem(
                                            navController = navController,
                                            viewModel = viewModel,
                                            days = listOf(monthAgendaDay),
                                            item = item,
                                            onHabitClick = { date ->
                                                viewModel.onDateClick(date)
                                                showHabitCheckInSheet = true
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(84.dp))
                    }
                }
            }
    }

    if (showNewTaskSheet) {
        val sheetViewModel: TaskEditViewModel = hiltViewModel(key = "calendar-new-task-$newTaskSession")
        val newTaskDate = selectedDate ?: DateUtils.todayStartMillis()
        LaunchedEffect(newTaskSession) { sheetViewModel.setInitialNewTaskDate(newTaskDate) }
        ModalBottomSheet(
            onDismissRequest = { showNewTaskSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        ) {
            Box(Modifier.fillMaxWidth().imePadding()) {
                Box(Modifier.fillMaxWidth().height(240.dp)) {
                    TaskEditScreen(
                        taskId = -1L,
                        onBack = { showNewTaskSheet = false },
                        inModalSheet = true,
                        viewModel = sheetViewModel,
                        onOpenFullScreen = {
                            showNewTaskSheet = false
                            navController.navigate(Screen.EditTask.build(-1L, newTaskDate))
                        },
                        onOpenSettings = {
                            showNewTaskSheet = false
                            navController.navigate(Screen.TaskTemplateSettings.route)
                        },
                    )
                }
            }
        }
    }

        if (showMonthDetail && mode == CalendarScreenMode.MONTH) {
            MonthDayDetailSheet(
                detail = selectedDayDetail?.takeIf { it.date == selectedDate },
                onDismiss = { showMonthDetail = false },
                onEventClick = { event ->
                    showMonthDetail = false
                    viewModel.startEditEvent(event)
                },
                onTaskClick = { task -> navController.navigate(Screen.DetailTask.build(task.id)) },
                onTaskToggle = { task, completed -> viewModel.toggleTask(task, completed) },
                onCourseClick = { course -> navController.navigate(Screen.EditCourse.build(course.id)) },
                onHabitClick = {
                    showMonthDetail = false
                    showHabitCheckInSheet = true
                },
            )
        }

        editingState?.let { state ->
            EditEventSheet(
                state = state,
                availableCategories = eventCategories,
                liveConflict = uiState.liveConflictInfo,
                onTitleChange = { newTitle ->
                    viewModel.updateEditingState(state.copy(title = newTitle))
                },
                onToggleAllDay = { newAllDay ->
                    viewModel.updateEditingState(state.copy(isAllDay = newAllDay))
                },
                onToggleHasTime = { newHasTime ->
                    viewModel.updateEditingState(
                        state.copy(
                            hasTime = newHasTime,
                            startHour = if (newHasTime && state.startHour == null) 9 else state.startHour,
                            startMinute = if (newHasTime && state.startMinute == null) 0 else state.startMinute,
                            endHour = if (newHasTime && state.endHour == null) 10 else state.endHour,
                            endMinute = if (newHasTime && state.endMinute == null) 0 else state.endMinute,
                        ),
                    )
                },
                onStartTimeChange = { h, m ->
                    viewModel.updateEditingState(state.copy(startHour = h, startMinute = m))
                },
                onEndTimeChange = { h, m ->
                    viewModel.updateEditingState(state.copy(endHour = h, endMinute = m))
                },
                onCategoryChange = { categoryId ->
                    viewModel.onEventCategoryChange(categoryId)
                },
                onManageCategories = viewModel::openCategoryManager,
                onNoteChange = { newNote ->
                    viewModel.updateEditingState(state.copy(note = newNote))
                },
                onReminderChange = { newReminder ->
                    viewModel.updateEditingState(state.copy(reminderMinutes = newReminder))
                },
                // Phase 31：重复规则（频率 / 间隔 / BYDAY / 结束方式）
                onRecurrenceChange = { newRule ->
                    viewModel.onRecurrenceChange(newRule)
                },
                onSave = { viewModel.saveEvent(state) },
                onDelete = { viewModel.deleteEventFromEditor() },
                onDismiss = { viewModel.clearEditor() },
            )
        }

        if (showCategoryManager) {
            com.example.personalassistant.feature.calendar.presentation.components.CategoryManagementDialog(
                categories = eventCategories,
                onDismiss = { viewModel.closeCategoryManager() },
                onUpsert = { viewModel.upsertCategory(it) },
                onDelete = { viewModel.deleteCategory(it) },
                errorMessage = categoryManagerError,
                onClearError = { viewModel.clearCategoryManagerError() },
            )
        }
    }
}

/** 点日程流的一行 —— 按 kind 回到对应的源对象 */
private fun openAgendaItem(
    navController: NavHostController,
    viewModel: CalendarViewModel,
    days: List<AgendaDay>,
    item: com.example.personalassistant.feature.calendar.presentation.components.AgendaItem,
    onHabitClick: (Long) -> Unit = {},
) {
    // Phase 28 P9：课程行直接带 courseId（key 里带了课时序号，拆不出课程 id）——
    // 用它跳转，不用在 days 里翻（那样会翻到 N 天 → 跳 N 次）。
    if (item.kind == AgendaKind.COURSE) {
        item.courseId?.let { courseId -> navController.navigate(Screen.EditCourse.build(courseId)) }
        return
    }
    days.forEach { day ->
        val detail = day.detail ?: return@forEach
        when (item.kind) {
            AgendaKind.EVENT -> detail.events
                .firstOrNull { "event-${it.id}" == item.key }
                ?.let { viewModel.startEditEvent(it) }
            AgendaKind.COURSE -> Unit // 上面已经处理完
            AgendaKind.TASK -> detail.tasks
                .firstOrNull { "task-${it.id}" == item.key }
                ?.let { navController.navigate(Screen.DetailTask.build(it.id)) }
            AgendaKind.HABIT -> detail.habits
                .firstOrNull { "habit-${it.habitId}" == item.key }
                ?.let { onHabitClick(day.date) }
        }
    }
}

/** 视图 → 路由 */
private fun routeOf(mode: CalendarScreenMode): String = when (mode) {
    CalendarScreenMode.DAY -> Screen.CalendarDay.route
    CalendarScreenMode.WEEK -> Screen.CalendarWeek.route
    CalendarScreenMode.MONTH -> Screen.CalendarMonth.route
}

/** 大标题：月份（"11 月"） */
private fun monthTitle(yearMonth: String): String {
    val parts = yearMonth.split("-")
    return if (parts.size == 2) "${parts[1].toInt()} 月" else yearMonth
}

@Composable
private fun EmptyViewPlaceholder(text: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
