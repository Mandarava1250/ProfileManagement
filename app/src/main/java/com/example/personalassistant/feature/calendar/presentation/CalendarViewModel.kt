package com.example.personalassistant.feature.calendar.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.di.DefaultDispatcher
import com.example.personalassistant.core.lunar.LunarCalendar
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.calendar.domain.model.CalendarConflictEntry
import com.example.personalassistant.feature.calendar.domain.model.CalendarDayCell
import com.example.personalassistant.feature.calendar.domain.model.CalendarDisplayPreferences
import com.example.personalassistant.feature.calendar.domain.model.CalendarViewType
import com.example.personalassistant.feature.calendar.domain.model.DayDetail
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.model.EventCategory
import com.example.personalassistant.feature.calendar.domain.model.EventConflictInfo
import com.example.personalassistant.feature.calendar.domain.model.MonthSummary
import com.example.personalassistant.feature.calendar.domain.repository.CalendarDisplayRepository
import com.example.personalassistant.feature.calendar.domain.usecase.AddEventUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.CancelEventReminderUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.DeleteEventCategoryUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.DeleteEventUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.DetectEventLiveConflictsUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.DetectEventSavedConflictsUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.ObserveDayDetailUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.ObserveEventCategoriesUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.ObserveMonthSummaryUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.ScheduleEventReminderResult
import com.example.personalassistant.feature.calendar.domain.usecase.ScheduleEventReminderUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.SetTaskTimeRangeUseCase
import com.example.personalassistant.feature.calendar.domain.model.AgendaScope
import com.example.personalassistant.feature.calendar.domain.util.agendaDates
import com.example.personalassistant.feature.calendar.presentation.components.AgendaDay
import com.example.personalassistant.feature.calendar.presentation.components.buildAgendaDay
import com.example.personalassistant.feature.calendar.domain.usecase.UpdateEventUseCase
import com.example.personalassistant.feature.calendar.domain.usecase.UpsertEventCategoryUseCase
import com.example.personalassistant.feature.calendar.domain.util.CalendarConflictDetector
import com.example.personalassistant.feature.calendar.domain.util.CalendarTaskFilter
import com.example.personalassistant.feature.calendar.domain.util.WeekCalculator
import com.example.personalassistant.feature.finance.domain.usecase.ObserveGlobalMonthlySumsUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveMonthlyBudgetUseCase
import com.example.personalassistant.feature.finance.domain.usecase.ObserveTodayPoolUseCase
import com.example.personalassistant.feature.habit.domain.repository.HabitDisplayRepository
import com.example.personalassistant.feature.habit.domain.usecase.CheckInHabitUseCase
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.usecase.ToggleTaskCompleteUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ObserveCurrentSemesterUseCase
import com.example.personalassistant.feature.timetable.domain.model.Semester
import com.example.personalassistant.feature.calendar.domain.usecase.ObserveUndatedTasksUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Phase 7c：日历主页 ViewModel
 *
 * ## 数据流
 * - 当前月份 [currentYearMonth] → 派生 monthStart / monthEnd / today 三个时间戳
 * - 用 [ObserveMonthSummaryUseCase] 拉该月范围的事件/任务/课程汇总
 * - 客户端把汇总转成 6×7 = 42 个 [CalendarDayCell]
 *
 * ## 操作
 * - [goToPrevMonth] / [goToNextMonth] / [goToToday]：切换显示月份
 * - [onDateClick]：选中某个日期（Sub-step 4 的 BottomSheet 用）
 * - [dismissDayDetail]：取消选中
 *
 * @OptIn(ExperimentalCoroutinesApi::class) for [flatMapLatest]
 * @OptIn(FlowPreview::class) for [debounce]
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val observeMonthSummary: ObserveMonthSummaryUseCase,
    private val observeDayDetail: ObserveDayDetailUseCase,
    private val observeUndatedTasks: ObserveUndatedTasksUseCase,
    private val addEvent: AddEventUseCase,
    private val updateEvent: UpdateEventUseCase,
    private val deleteEventUseCase: DeleteEventUseCase,
    private val scheduleEventReminder: ScheduleEventReminderUseCase,
    private val cancelEventReminder: CancelEventReminderUseCase,
    // Phase 8 Sub-step 9：事件分类管理
    private val observeEventCategories: ObserveEventCategoriesUseCase,
    private val upsertEventCategory: UpsertEventCategoryUseCase,
    private val deleteEventCategory: DeleteEventCategoryUseCase,
    // Phase 8 Sub-step 9 Step 4.2：事件冲突检测
    private val detectLiveConflict: DetectEventLiveConflictsUseCase,
    private val detectSavedConflict: DetectEventSavedConflictsUseCase,
    // Phase 8 Sub-step 9 Step 5：农历日期转换（用于月视图角标）
    private val lunarCalendar: LunarCalendar,
    // Phase 14：今日概览（预算横条）—— 跨 feature 取记账数据
    private val observeMonthlyBudget: ObserveMonthlyBudgetUseCase,
    private val observeTodayPool: ObserveTodayPoolUseCase,
    private val observeGlobalMonthlySums: ObserveGlobalMonthlySumsUseCase,
    // Phase 14：日视图里直接勾选待办完成
    private val toggleTaskComplete: ToggleTaskCompleteUseCase,
    // Phase 14：周视图（课表风格）—— 跨 feature 取课表与事件数据
    private val observeCurrentSemester: ObserveCurrentSemesterUseCase,
    // Phase 20.3：日历「显示设置」（课程 / 清单项 / 已完成）
    private val calendarDisplayRepository: CalendarDisplayRepository,
    // Phase 20.3：「习惯打卡」开关复用习惯模块的（key = habit_show_in_calendar）
    private val habitDisplayRepository: HabitDisplayRepository,
    // Phase 20.1：给清单项设置 / 清除时间段
    private val setTaskTimeRange: SetTaskTimeRangeUseCase,
    // Phase 24B：习惯打卡写入口 —— 走 habit 域的 UseCase，
    // 跟 toggleTask 走 ToggleTaskCompleteUseCase 是同一个规矩（规则只在习惯域里定义一份）
    private val checkInHabitUseCase: CheckInHabitUseCase,
    @DefaultDispatcher private val computationDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _currentYearMonth = MutableStateFlow(DateUtils.currentYearMonth())
    val currentYearMonth: StateFlow<String> = _currentYearMonth.asStateFlow()

    // Phase 14：默认落在「日」视图 —— 日历 Tab 就是 App 的首屏，
    // 而「日」视图承载的就是「今日」：今日课程 + 今日待办 + 预算横条 + 1 小时时间轴。
    private val _viewType = MutableStateFlow(CalendarViewType.DAY)
    val viewType: StateFlow<CalendarViewType> = _viewType.asStateFlow()

    // Phase 14：日视图默认锚定今天（原来默认 null，进日视图会显示「请回到今天」）
    private val _selectedDate = MutableStateFlow<Long?>(DateUtils.todayStartMillis())
    val selectedDate: StateFlow<Long?> = _selectedDate.asStateFlow()

    // Phase 27：三种聚合范围各一条流 —— 日 / 工作日 / 休息日。
    // 独立 StateFlow，不进主 combine —— 切范围只是换个筛选条件，
    // 不该牵动整条订阅链重建。
    /** 选中日的日程流（1 天） */
    val dayAgendaDays: StateFlow<List<AgendaDay>> = agendaDaysFlow(AgendaScope.DAY)

    /** 所在那一周工作日（周一~周五）的日程流 */
    val workdayAgendaDays: StateFlow<List<AgendaDay>> = agendaDaysFlow(AgendaScope.WORKDAY)

    /** 所在那一周休息日（周六日）的日程流 */
    val restdayAgendaDays: StateFlow<List<AgendaDay>> = agendaDaysFlow(AgendaScope.RESTDAY)

    /** 所在那一周整周（周一 ~ 周日）的日程流 —— 周视图用，七天连成一条 */
    val weekAgendaDays: StateFlow<List<AgendaDay>> = agendaDaysFlow(AgendaScope.WEEK)

    // Phase 26：翻页单位。跟路由绑定 —— 日翻天、周翻周、月翻月。
    private val _navUnit = MutableStateFlow(CalendarNavUnit.DAY)
    val navUnit: StateFlow<CalendarNavUnit> = _navUnit.asStateFlow()

    /**
     * 日程流聚合出来的天（按日期升序）。
     *
     * **「日日程」只有一天** —— 不展开成整周。整周是「工作日 / 休息日日程」才做的事。
     */
    private fun agendaDaysFlow(scope: AgendaScope): StateFlow<List<AgendaDay>> =
        _selectedDate
            .flatMapLatest { date ->
                if (date == null) flowOf(emptyList()) else observeAgendaDays(date, scope)
            }
            .flowOn(computationDispatcher)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList(),
            )

    /**
     * Sub-step 5：编辑状态（null = 关闭 EditEventSheet）
     */
    private val _editingState = MutableStateFlow<EventEditState?>(null)
    val editingState: StateFlow<EventEditState?> = _editingState.asStateFlow()

    /**
     * Sub-step 5：保存/删除事件时的瞬时错误（Snackbar 用）
     */
    private val _editorError = MutableStateFlow<String?>(null)
    val editorError: StateFlow<String?> = _editorError.asStateFlow()

    /**
     * Phase 20.1：正在编辑「时间段」的清单项（null = 编辑器关闭）
     *
     * 与事件的 [_editingState] 分开 —— 两者是两套完全不同的表单。
     */
    private val _editingTaskTimeRange = MutableStateFlow<Task?>(null)
    val editingTaskTimeRange: StateFlow<Task?> = _editingTaskTimeRange.asStateFlow()

    /**
     * Phase 8 Sub-step 9：事件分类列表（Flow）
     *
     * - 由 EventCategoryRepository.observeAll() 提供
     * - UI 用：EditEventSheet 里的 CategorySelectorRow + CategoryManagementDialog
     */
    val eventCategories: StateFlow<List<EventCategory>> = observeEventCategories()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /**
     * Phase 20.3：日历「显示设置」
     *
     * - 课程 / 清单项 / 已完成 三个开关走日历自己的 DataStore
     * - 习惯打卡开关复用习惯模块的 HabitDisplayRepository（key = habit_show_in_calendar），
     *   两边共用同一个 key，用户只看到一个开关
     *
     * UI 用：CalendarDisplaySettingsSheet
     */
    val displayPreferences: StateFlow<CalendarDisplayPreferences> = combine(
        calendarDisplayRepository.observe(),
        habitDisplayRepository.observeShowInCalendar(),
    ) { prefs, showHabits -> prefs.copy(showHabits = showHabits) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CalendarDisplayPreferences(),
        )

    /**
     * Phase 14：今日概览 —— 日视图顶部那条预算横条的数据
     *
     * **另开一个 StateFlow**，不塞进 uiState：
     * uiState 已经有 6 路 combine，再加就是第 7 路，会把
     * 「combine 最多 5 路」的便利重载顶掉，得改成 vararg 折叠。
     *
     * 口径固定为「真实当月」，不跟随视图切月 —— 预算横条说的是
     * 「你这个月还剩多少」，翻到 8 月看历史时它不该跟着变。
     */
    val todayOverview: StateFlow<TodayOverview> = combine(
        observeMonthlyBudget(),
        observeTodayPool(),
        observeGlobalMonthlySums(),
    ) { budget, pool, sums ->
        TodayOverview(
            monthBudget = budget,
            dailyPool = pool,
            // 领域层（GlobalMonthlySums）是整数「分」，TodayOverview 是 UI 状态（约定用「元」）
            // → 在边界上换算。sums 为 null 时保持 null（「拿不到」和「花光 0」不是一回事）。
            monthSpent = sums?.expense?.let { centsToYuan(it) },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TodayOverview(),
    )

    /**
     * Phase 8 Sub-step 9：分类管理 Dialog 显示状态
     */
    private val _showCategoryManager = MutableStateFlow(false)
    val showCategoryManager: StateFlow<Boolean> = _showCategoryManager.asStateFlow()

    /**
     * Phase 8 Sub-step 9：分类管理错误信息
     */
    private val _categoryManagerError = MutableStateFlow<String?>(null)
    val categoryManagerError: StateFlow<String?> = _categoryManagerError.asStateFlow()

    /**
     * Phase 8 Sub-step 9 Step 4.2：编辑实时冲突（debounce 后）
     *
     * - null = 编辑器未打开（_editingState == null）
     * - 非 null = [detectLiveConflict] 的最新结果（含整天 / 学期外等空冲突场景）
     */
    private val _liveConflictInfo = MutableStateFlow<EventConflictInfo?>(null)
    val liveConflictInfo: StateFlow<EventConflictInfo?> = _liveConflictInfo.asStateFlow()

    /**
     * Phase 8 Sub-step 9 Step 4.2：已保存事件冲突 map
     *
     * - key = event.id
     * - value = 该事件对应的 EventConflictInfo
     * - selectedDayDetail 为 null / weekNumber 为空 → map 为空
     */
    private val _savedConflictsByEventId = MutableStateFlow<Map<Long, EventConflictInfo>>(emptyMap())
    val savedConflictsByEventId: StateFlow<Map<Long, EventConflictInfo>> = _savedConflictsByEventId.asStateFlow()

    // "今天"会跨午夜；不能像旧实现那样在 ViewModel 构造时固定一次。
    private val _today = MutableStateFlow(DateUtils.todayStartMillis())

    /**
     * 主 UI State。
     *
     * `_currentYearMonth` 变化 → flatMapLatest 重新订阅 ObserveMonthSummaryUseCase
     * 拿到新月份的 MonthSummary → 客户端转 42 个 cell。
     */
    val uiState: StateFlow<CalendarUiState> = combine(
        combine(_currentYearMonth, _today) { yearMonth, today -> yearMonth to today }
            .flatMapLatest { (yearMonth, today) ->
                val monthStart = DateUtils.monthStartMillis(yearMonth)
                val monthEnd = DateUtils.monthEndMillis(yearMonth)
                observeMonthSummary(monthStart, monthEnd, today)
            },
        _liveConflictInfo,
        _savedConflictsByEventId,
    ) { summary, live, saved ->
        buildUiState(summary, live, saved)
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CalendarUiState(
                yearMonth = DateUtils.currentYearMonth(),
                monthCells = emptyList(),
                summary = emptyMap(),
                today = _today.value,
            ),
        )

    /**
     * 选中日期的 DayDetail（Sub-step 4 用）
     */
    val selectedDayDetail: StateFlow<com.example.personalassistant.feature.calendar.domain.model.DayDetail?> =
        _selectedDate
            .flatMapLatest { date ->
                if (date == null) flowOf(null) else observeDayDetail(date)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = null,
            )

    /**
     * Phase 20.5：当天「清单项 ↔ 课程」的冲突
     *
     * - 只算**带时间段**的清单项（没时段的清单项不占轴，也谈不上冲突）
     * - 课程取当天那份（已按周次规则过滤）
     * - UI 用：复用 ConflictWarningBanner（转成 EventConflictInfo 喂给它）
     */
    val dayConflicts: StateFlow<List<CalendarConflictEntry>> = selectedDayDetail
        .map { detail ->
            detail?.let {
                CalendarConflictDetector.detect(
                    dayStart = it.date,
                    courses = it.courses,
                    timedTasks = it.tasks.filter { task -> CalendarTaskFilter.isTimed(task) },
                    weekNumber = it.weekNumber,
                )
            } ?: emptyList()
        }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /**
     * 周视图 7 个 cell（基于当前选中日期所在的周）
     *
     * - 选中日期变化 → flatMapLatest 重新订阅 ObserveMonthSummaryUseCase(weekStart, weekEnd+1, today)
     * - 输出 List<CalendarDayCell> 共 7 个（周一~周日），用于周视图组件
     *
     * Sub-step 4：周视图组件（WeekCalendarView）订阅这个流
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val weekCells: StateFlow<List<CalendarDayCell>> = combine(
        _selectedDate.filterNotNull(),
        _today,
    ) { date, today -> date to today }
        .flatMapLatest { (date, today) ->
            val (weekStart, weekEndExclusive) = computeWeekRange(date)
            observeMonthSummary(weekStart, weekEndExclusive, today)
                .map { summary -> generateWeekCells(date, summary, today) }
        }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /**
     * Phase 14：周视图（课表风格）数据
     *
     * 课程按「当前学期 + 第几周」查 —— 这样单双周课、起始周次都自动生效，
     * 不需要在 UI 层再算一遍 [Course.appliesToWeek]。
     * 事件按日期范围查，跨月的那一周也能拿全。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val weekTimeline: StateFlow<WeekTimeline> = _selectedDate
        .filterNotNull()
        .flatMapLatest { date -> observeWeekTimeline(date) }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = WeekTimeline(),
        )

    // 注意：本 init 块必须放在 uiState / selectedDayDetail / weekCells 之后。
    // viewModelScope 的调度器是 Dispatchers.Main.immediate，构造期 launch 的协程体
    // 会在主线程上内联立即执行一次；若此时下方属性尚未按声明顺序完成初始化，
    // selectedDayDetail 读到的就是 null，filterNotNull() 内部 collect 直接 NPE，
    // 表现为「一进日历 Tab 就崩溃」。
    init {
        // 1. 编辑实时冲突：_editingState debounce(150ms) → detectLiveConflict
        // 关闭编辑器（state=null）时短路 emit null
        // 不用 flatMapLatest 是为了让 collect 内可以做"状态判定 → null or detect"
        // （flow { emit(...) } + flowOf(null) 的类型推断会让结果退化为 Flow<Nothing?>）
        //
        // 防御性 runCatching：草稿态 title="" 时 [EventEditState.toEvent] 会触发 Event.require()。
        // 我们先显式判断 title.isBlank() 跳过 detect（草稿态 emit null 表示"无冲突"），
        // 再用 runCatching 兜底，避免异常泄露到 viewModelScope。
        viewModelScope.launch {
            _editingState
                .debounce(150L)
                .collect { state ->
                    val info = when {
                        state == null -> null
                        state.title.isBlank() -> null
                        else -> runCatching {
                            // ⚠️ 用 toEventForDisplay：冲突要按「用户正在看的那天」判，
                            // 不是锚点那天（编辑 occurrence 时两者不同）。
                            detectLiveConflict(state.toEventForDisplay(0L, 0L))
                        }.getOrNull()
                    }
                    _liveConflictInfo.value = info
                }
        }

        // 2. 已保存冲突：selectedDayDetail 变化 → 对每个有 id 的 event 串行检测
        // weekNumber 为空时直接短路返回 emptyMap
        viewModelScope.launch {
            selectedDayDetail
                .filterNotNull()
                .map { detail -> buildSavedConflicts(detail) }
                .collect { _savedConflictsByEventId.value = it }
        }
    }

    fun goToPrevMonth() {
        _currentYearMonth.value = shiftMonth(_currentYearMonth.value, -1)
    }

    fun goToNextMonth() {
        _currentYearMonth.value = shiftMonth(_currentYearMonth.value, 1)
    }

    fun goToToday() {
        _currentYearMonth.value = DateUtils.currentYearMonth()
    }

    /**
     * Phase 15 P1-2.4：直接跳到指定年月（月份选择器用）
     *
     * 原来只能靠 [goToPrevious] / [goToNext] 一格格挪月份，
     * 跨几个月要按好几次 —— 月份选择器一次点中。
     *
     * @param month 1..12
     */
    fun goToYearMonth(year: Int, month: Int) {
        _currentYearMonth.value = "%04d-%02d".format(year, month)
    }

    fun onDateClick(date: Long) {
        _selectedDate.value = date
    }

    fun dismissDayDetail() {
        _selectedDate.value = null
    }

    fun setViewType(type: CalendarViewType) {
        _viewType.value = type
        // 切换到周/日视图时，把 selectedDate 设为今天（首次进入视图的位置）
        if (_selectedDate.value == null) {
            _selectedDate.value = _today.value
        }
    }

    /**
     * Sub-step 4：通用「上一个」按钮
     * - MONTH：上个月
     * - WEEK：上一周
     * - DAY：上一天
     */
    fun goToPrevious() {
        // Phase 26：翻页单位跟着当前路由走，不再看 viewType ——
        // 「工作日日程」聚合的是整周，翻一次就得翻一周。
        when (_navUnit.value) {
            CalendarNavUnit.MONTH -> _currentYearMonth.value = shiftMonth(_currentYearMonth.value, -1)
            CalendarNavUnit.WEEK -> _selectedDate.value = _selectedDate.value?.let { shiftDay(it, -7) } ?: _today.value
            CalendarNavUnit.DAY -> _selectedDate.value = _selectedDate.value?.let { shiftDay(it, -1) } ?: _today.value
        }
    }

    /**
     * Sub-step 4：通用「下一个」按钮
     * - MONTH：下个月
     * - WEEK：下一周
     * - DAY：下一天
     */
    fun goToNext() {
        when (_navUnit.value) {
            CalendarNavUnit.MONTH -> _currentYearMonth.value = shiftMonth(_currentYearMonth.value, 1)
            CalendarNavUnit.WEEK -> _selectedDate.value = _selectedDate.value?.let { shiftDay(it, 7) } ?: _today.value
            CalendarNavUnit.DAY -> _selectedDate.value = _selectedDate.value?.let { shiftDay(it, 1) } ?: _today.value
        }
    }

    /**
     * Sub-step 4：通用「回到今天」按钮
     * - MONTH：跳回当前月
     * - WEEK/DAY：把选中日期设为今天
     */
    fun goToCurrent() {
        _currentYearMonth.value = DateUtils.currentYearMonth()
        _selectedDate.value = _today.value
    }

    /** 页面回到前台时调用：跨午夜后同步“今天”，但保留用户正在手动查看的其它日期。 */
    fun refreshToday(todayStart: Long = DateUtils.todayStartMillis()) {
        val oldToday = _today.value
        val refreshed = todayStart
        if (refreshed == oldToday) return

        val wasFollowingToday = _selectedDate.value == oldToday
        val wasShowingCurrentMonth = _currentYearMonth.value == DateUtils.formatDate(oldToday).take(7)
        _today.value = refreshed
        if (wasFollowingToday) _selectedDate.value = refreshed
        if (wasShowingCurrentMonth) _currentYearMonth.value = DateUtils.currentYearMonth()
    }

    /**
     * Phase 14：日视图里直接勾选待办完成
     *
     * 走 task 域自己的 [ToggleTaskCompleteUseCase]，不直接碰 Repository ——
     * 这样「勾选完成」的规则（要不要顺带刷新零钱池、要不要改重复任务的下一期）
     * 只在 task 域里定义一份。
     */
    fun toggleTask(task: Task, completed: Boolean) {
        viewModelScope.launch { toggleTaskComplete(task.id, completed) }
    }

    // ===== Sub-step 5：事件编辑动作 =====

    /**
     * 启动「编辑已有事件」编辑器。
     *
     * Phase 33：原先紧挨着的 `startAddEvent()`（新建事件）已经删掉 ——
     * 日历的「新建」按钮改走「新建任务」，日程由任务的起止时段表达。
     */
    fun startEditEvent(event: Event) {
        _editingState.value = EventEditState.fromEvent(event)
    }

    /**
     * 关闭编辑器（取消/保存/删除后调用）。
     */
    fun clearEditor() {
        _editingState.value = null
        _editorError.value = null
    }

    /**
     * 直接修改编辑状态（表单字段变更用）。
     */
    fun updateEditingState(state: EventEditState) {
        _editingState.value = state
    }

    /**
     * Phase 8 Sub-step 9：分类选择变化（EditEventSheet 内的 Chip 切换）
     *
     * - [categoryId] = null → 无分类
     * - [categoryId] != null → 关联到该分类
     *
     * 只修改 [editingState] 的 categoryId，不持久化（等 saveEvent 才落库）
     */
    fun onEventCategoryChange(categoryId: Long?) {
        _editingState.value?.let { current ->
            // 修复：选分类时同步色块颜色 —— 主视图（MonthTagList / WeekCalendarView）
            // 渲染只读 event.color，之前只改 categoryId，用户看不到任何变化。
            val color = categoryId
                ?.let { id -> eventCategories.value.firstOrNull { it.id == id }?.color }
                ?: Event.DEFAULT_COLOR
            _editingState.value = current.copy(categoryId = categoryId, color = color)
        }
    }

    /**
     * Phase 31：重复规则变化（EditEventSheet 里的频率 / 间隔 / BYDAY / 结束方式）
     *
     * - [rule] = null → 不重复
     * - 非 null → 提交时 toRfcString() 写入 DB 的 `events.rrule`
     *
     * 只修改 [editingState] 的 recurrence，不持久化（等 saveEvent 才落库）
     */
    fun onRecurrenceChange(rule: com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule?) {
        _editingState.value?.let { current ->
            _editingState.value = current.copy(recurrence = rule)
        }
    }

    /**
     * Phase 8 Sub-step 9：打开分类管理 Dialog
     */
    fun openCategoryManager() {
        _categoryManagerError.value = null
        _showCategoryManager.value = true
    }

    /**
     * Phase 8 Sub-step 9：关闭分类管理 Dialog
     */
    fun closeCategoryManager() {
        _showCategoryManager.value = false
        _categoryManagerError.value = null
    }

    /**
     * Phase 8 Sub-step 9：upsert 分类（新建/编辑）
     *
     * - 失败时写 [_categoryManagerError]，Dialog 显示
     * - 成功时 Flow 自动 emit 新列表（eventCategories 自动更新）
     */
    fun upsertCategory(category: EventCategory) {
        viewModelScope.launch {
            try {
                val savedId = upsertEventCategory(category)
                _categoryManagerError.value = null
                // 修复：新建分类后自动选中到当前事件 ——
                // 之前 upsert 返回 Unit，用户建完还得自己再点一次 chip 才算选中。
                // 改的是当前已选分类时，同步把颜色更新过来。
                _editingState.value?.let { current ->
                    when {
                        category.id == 0L ->
                            _editingState.value = current.copy(
                                categoryId = savedId,
                                color = category.color,
                            )
                        current.categoryId == category.id ->
                            _editingState.value = current.copy(color = category.color)
                    }
                }
            } catch (e: IllegalArgumentException) {
                _categoryManagerError.value = e.message ?: "保存分类失败"
            }
        }
    }

    /**
     * Phase 8 Sub-step 9：删除分类
     */
    fun deleteCategory(id: Long) {
        viewModelScope.launch {
            try {
                deleteEventCategory(id)
                _categoryManagerError.value = null
            } catch (e: IllegalArgumentException) {
                _categoryManagerError.value = e.message ?: "删除分类失败"
            }
        }
    }

    /**
     * Phase 8 Sub-step 9：清除分类管理错误状态（Dialog 关闭时调用）
     */
    fun clearCategoryManagerError() {
        _categoryManagerError.value = null
    }

    /**
     * 清除错误状态（Snackbar 显示后调用）。
     */
    fun clearError() {
        _editorError.value = null
    }

    /**
     * 保存事件（新建 or 更新）
     *
     * - originalId == 0 → 走 AddEventUseCase
     * - originalId > 0 → 走 UpdateEventUseCase
     *
     * 失败时（require 抛 IllegalArgumentException）写 _editorError，成功则清空编辑器。
     *
     * 设计取舍：createdAt / updatedAt 都用 System.currentTimeMillis()。
     * 更新场景下保留原 createdAt 会引入额外的 repo 查询，收益小，先简化。
     *
     * ## Phase 8 Sub-step 1：提醒同步
     * 事件写入成功后，根据 reminderMinutes / startTime 决定：
     * - 都有效 → schedule 一次（覆盖旧的 PendingIntent）
     * - 任意无效 → 如果是更新场景（originalId > 0），额外 cancel 一次（清残留）
     * - 新建场景下无效无需 cancel（本来就没旧提醒）
     *
     * ## Phase 31：更新时先取消「旧 occurrence 闹钟」，再排新的
     *
     * 重复事件的闹钟是**一把一把**排的（每个 occurrence 一把，data uri 带日期）。
     * 改重复规则 / 改锚点日期 → occurrence 日期变了 → **旧 uri 再也不会被取消** ❌
     * 改成不重复（recurrence = null）→ 只排一条 `event://{id}`，
     * 而旧的一堆 occurrence 闹钟还挂着 ❌
     *
     * 所以更新场景必须拿**旧事件**（旧的重复规则 + 旧锚点，见
     * [EventEditState.originalEvent]）先 cancel 一遍，再排新的。
     */
    fun saveEvent(state: EventEditState) {
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                // ⚠️ toEvent 写回的是**锚点日期**（不是 occurrence 日期）—— 见 EventEditState
                var event = state.toEvent(createdAt = now, updatedAt = now)
                var reminderResult: ScheduleEventReminderResult? = null
                if (state.originalId == 0L) {
                    val newId = addEvent(event)
                    event = event.copy(id = newId)
                    reminderResult = syncReminder(event, previous = null, isExisting = false)
                } else {
                    updateEvent(event)
                    // 旧事件快照：取消旧的 occurrence 闹钟要用它（旧的规则 / 旧的锚点）
                    reminderResult = syncReminder(
                        event,
                        previous = state.originalEvent,
                        isExisting = state.originalId > 0L,
                    )
                }
                _editingState.value = null
                _editorError.value = null
                // ⚠️ 提醒被截断要说给用户听 ——
                // 「每天重复」的事件只能排 N 条闹钟，从第 31 天起就会静默失声。
                // 不说的话他只会觉得「这 App 的提醒不可靠」。
                val dropped = reminderResult?.droppedOccurrences ?: 0
                if (dropped > 0) {
                    val scheduledCount = reminderResult?.scheduled ?: 0
                    val cap = ScheduleEventReminderUseCase.MAX_ALARMS_PER_EVENT
                    _editorError.value = "提醒只覆盖了前 $scheduledCount 次，「每天重复」的事件最多排 $cap 条闹钟，其余 $dropped 次不会再响。"
                }
            } catch (e: IllegalArgumentException) {
                _editorError.value = e.message ?: "保存失败"
            }
        }
    }

    /**
     * 根据 event 当前 reminder 状态与调度器同步。
     *
     * - reminder 非空 + startTime 非空 → schedule
     * - reminder 空 / startTime 空 → cancel
     *
     * ## ⚠️ 顺序：先 cancel 旧的，再 schedule 新的
     *
     * occurrence 闹钟的 data uri 只带日期（`event://{id}/{date}`）——
     * 新旧 occurrence 同一天时 uri **完全相同**。
     * 先排后取消的话，刚排上的新闹钟会被自己取消掉（`FLAG_UPDATE_CURRENT` 复用同一个 PendingIntent）。
     *
     * @param previous 打开编辑器时的旧事件快照（null = 新建 / 没有旧事件）
     */
    private suspend fun syncReminder(
        event: Event,
        previous: Event?,
        isExisting: Boolean,
    ): ScheduleEventReminderResult {
        // 1. 更新场景：先取消旧的（用**旧事件** —— occurrence 闹钟是按旧规则 + 旧锚点展开的，
        //    拿新事件去取消会漏掉旧规则排出来的那批）
        if (isExisting && previous != null && previous.id == event.id) {
            cancelEventReminder(previous)
        }
        // 2. 再按新状态排 / 取消
        val canSchedule = event.reminder != null && event.startTime != null
        if (canSchedule) {
            return scheduleEventReminder.scheduleWithResult(event)
        }
        // 3. 提醒被清空 → 取消旧闹钟。
        //
        // ⚠️ 只有**更新**才需要取消 —— 新建时从来没排过任何闹钟。
        //    判据用 [isExisting]（= 草稿的 originalId），**不能用 event.id**：
        //    新建保存后 event.id 是新分配的行 id，一样 > 0。
        if (isExisting) {
            cancelEventReminder(previous ?: event)
        }
        return ScheduleEventReminderResult.NOT_SCHEDULED
    }

    /**
     * 删除当前编辑器里的事件（仅 originalId > 0 的情况下有意义）。
     *
     * 新建模式下保存失败也可用于放弃草稿，但 UseCase 内部会 require id > 0。
     * 失败写 _editorError，成功关闭编辑器。
     *
     * 删除时同时取消闹钟（即使 reminder 为 null 也要 cancel，避免旧 PendingIntent 残留）。
     */
    fun deleteEventFromEditor() {
        val current = _editingState.value ?: return
        if (current.originalId == 0L) {
            // 新建草稿 → 直接关闭编辑器
            _editingState.value = null
            return
        }
        viewModelScope.launch {
            try {
                deleteEventUseCase(current.originalId)
                // Phase 31：重复事件的 occurrence 闹钟也要一起取消
                //
                // 优先用**原始快照**（它带旧的重复规则 + 旧的锚点）——
                // 表单里的规则可能已经被用户改过了，用它算出来的 occurrence 日期对不上旧闹钟。
                val event = current.originalEvent ?: runCatching {
                    current.toEvent(createdAt = 0L, updatedAt = 0L)
                }.getOrNull()
                if (event != null) {
                    cancelEventReminder(event)
                } else {
                    cancelEventReminder(current.originalId)
                }
                _editingState.value = null
                _editorError.value = null
            } catch (e: IllegalArgumentException) {
                _editorError.value = e.message ?: "删除失败"
            }
        }
    }

    // ===== Phase 20.3：日历「显示设置」 =====

    /**
     * 课程在日历里显不显示
     */
    fun setShowCourses(enabled: Boolean) {
        viewModelScope.launch { calendarDisplayRepository.setShowCourses(enabled) }
    }

    /**
     * 清单项在日历里显不显示
     */
    fun setShowTasks(enabled: Boolean) {
        viewModelScope.launch { calendarDisplayRepository.setShowTasks(enabled) }
    }

    /**
     * 已完成的清单项在日历里显不显示
     */
    fun setShowCompleted(enabled: Boolean) {
        viewModelScope.launch { calendarDisplayRepository.setShowCompleted(enabled) }
    }

    /**
     * 习惯打卡在日历里显不显示
     *
     * 走习惯模块的 HabitDisplayRepository（key = habit_show_in_calendar）——
     * 与习惯页共用同一个开关。
     */
    fun setShowHabits(enabled: Boolean) {
        viewModelScope.launch { habitDisplayRepository.setShowInCalendar(enabled) }
    }

    // ===== Phase 24B：习惯打卡 =====

    /**
     * 打卡 / 撤销打卡
     *
     * 走习惯模块的 CheckInHabitUseCase —— 规则（一天一条 + count 累加、
     * 减到 0 删行、并发不丢次数）都定义在 habit 域里，日历这边不重复实现。
     *
     * @param date 打卡落在哪一天（当天 00:00 的毫秒时间戳）—— 传过去的日期就是**补卡**
     * @param delta +1 打卡 / -1 撤销
     */
    fun checkInHabit(habitId: Long, date: Long, delta: Int) {
        viewModelScope.launch {
            runCatching { checkInHabitUseCase(habitId, date, delta) }
                .onFailure { error -> _editorError.value = error.message ?: "打卡失败" }
        }
    }

    // ===== Phase 20.1：清单项时间段 =====

    /**
     * 打开「设置时间段」编辑器
     */
    fun startEditTaskTimeRange(task: Task) {
        _editingTaskTimeRange.value = task
    }

    /**
     * 关闭「设置时间段」编辑器
     */
    fun clearTaskTimeRangeEditor() {
        _editingTaskTimeRange.value = null
    }

    /**
     * 保存清单项的时间段
     *
     * @param startAt / endAt 都传 null = 清除时间段
     */
    fun saveTaskTimeRange(taskId: Long, startAt: Long?, endAt: Long?) {
        viewModelScope.launch {
            setTaskTimeRange(taskId, startAt, endAt)
            _editingTaskTimeRange.value = null
        }
    }

    // ===== 内部 =====

    /**
     * 周视图数据源：本周 7 天，每天的课程 + 事件 + 清单项
     */
    private fun observeWeekTimeline(date: Long): Flow<WeekTimeline> {
        val (weekStart, _) = computeWeekRange(date)
        return combine(
            observeCurrentSemester(),
            observeWeekDayDetails(weekStart),
            observeUndatedTasks(),
            displayPreferences,
        ) { semester, dayDetails, undatedTasks, prefs ->
            WeekTimelineInput(semester, dayDetails, undatedTasks, prefs)
        }
            .map { input ->
                val (semester, dayDetails) = input.semester to input.dayDetails
                val weekNumber = semester?.let {
                    WeekCalculator.weekNumber(date, it.startDate, it.endDate)
                }
                // 没有学期或不在学期内 → 这一周没有课（周视图只显示事件与清单项）
                val hasCourses = semester != null && weekNumber != null
                WeekTimeline(
                    weekStart = weekStart,
                    days = (0 until WeekTimeline.DAY_COUNT).map { offset ->
                        val dayOfWeek = offset + 1
                        val dayDate = weekStart + offset * WeekTimeline.ONE_DAY_MILLIS
                        // Phase 20.2（过滤点 3）：事件与清单项都取「这一天自己的 DayDetail」——
                        // 1) 清单项按它占用天归位（带时间段的落在时段覆盖的那些天）
                        // 2) 跨午夜的事件在第二天也能看到它的尾巴（Phase 20.7）
                        // 3) 与日视图同源 —— 不会出现「日视图有、周视图没有」
                        val dayDetail = dayDetails.getOrNull(offset)
                        WeekDayColumn(
                            date = dayDate,
                            dayOfWeek = dayOfWeek,
                            // Phase 30 P6.3：课程也取「这一天自己的 DayDetail」——
                            // 那边已经把停课 / 改期算进去了（挪走的课不在原日期、挪来的课在新日期），
                            // 跟日视图同源 —— 不会出现「日视图没有、周视图还有」。
                            //
                            // ⚠️ 以前这里走 `getCoursesByWeek` —— 它只按周次规则过滤，
                            // **不知道停课 / 改期**，挪走的课会赖在原日期上。
                            courses = if (hasCourses) dayDetail?.courses.orEmpty() else emptyList(),
                            events = dayDetail?.events.orEmpty(),
                            tasks = dayDetail?.tasks.orEmpty(),
                            // Phase 24B：习惯打卡跟着自己那天走（习惯没有时刻，进全天标签区）
                            habits = dayDetail?.habits.orEmpty(),
                        )
                    },
                    undatedTasks = input.prefs.filterTasks(input.undatedTasks),
                )
            }
    }

    private data class WeekTimelineInput(
        val semester: Semester?,
        val dayDetails: List<DayDetail>,
        val undatedTasks: List<Task>,
        val prefs: CalendarDisplayPreferences,
    )

    /**
     * 一周七天的当天详情（任务就是从这儿来的）。
     *
     * 每列要显示自己那天的任务，所以七天都要拿到 —— 复用 [observeDayDetail]，
     * 不动数据层接口。
     */
    private fun observeWeekDayDetails(weekStart: Long): Flow<List<com.example.personalassistant.feature.calendar.domain.model.DayDetail>> {
        val flows = (0 until WeekTimeline.DAY_COUNT).map { offset ->
            observeDayDetail(weekStart + offset * WeekTimeline.ONE_DAY_MILLIS)
        }
        return combine(flows) { array -> array.toList() }
    }

    /**
     * 日程流要聚合的那几天的详情。
     *
     * 「日日程」只有一天；「工作日 / 休息日」是那一周的 5 天 / 2 天。
     * 每一天各自 observe 一次 DayDetail —— 数据层接口不动。
     */
    private fun observeAgendaDays(
        anchor: Long,
        scope: AgendaScope,
    ): Flow<List<AgendaDay>> {
        val flows = agendaDates(anchor, scope).map { observeDayDetail(it) }
        return combine(flows) { array -> array.toList() }
            .map { details -> details.map { buildAgendaDay(it) } }
    }

    /**
     * 按当前路由切到对应的视图。
     *
     * 路由 → 视图的映射在这里收口：网格视图同步 [viewType]（老代码还在用），
     * 日程流同步 [agendaScope]，翻页单位同步 [navUnit]。
     */
    fun applyMode(mode: CalendarScreenMode) {
        when (mode) {
            CalendarScreenMode.DAY -> {
                _viewType.value = CalendarViewType.DAY
                _navUnit.value = CalendarNavUnit.DAY
            }
            CalendarScreenMode.WEEK -> {
                _viewType.value = CalendarViewType.WEEK
                _navUnit.value = CalendarNavUnit.WEEK
            }
            CalendarScreenMode.MONTH -> {
                _viewType.value = CalendarViewType.MONTH
                _navUnit.value = CalendarNavUnit.MONTH
            }
        }
    }

    /**
     * 月网格缓存（性能优化）。
     *
     * [uiState] 的 combine 有三个源：月汇总、实时冲突、已存冲突。
     * 后两者只在「编辑事件 / 检测到冲突」时变化，跟月网格本身毫无关系，
     * 但每次变化都会让 [buildUiState] 重跑一遍 ——
     * 42 格构造 + 42 次农历换算（农历换算是重量级操作）全部白做。
     *
     * 这里把月网格按 (yearMonth, summary, today) 缓存：
     * 只有月份或当月数据真的变了才重建；冲突信息变化时直接复用同一份 cell 列表。
     *
     * 语义等价性：同样的 (yearMonth, summary, today) 一定生成同样的 cells / lunarLabels，
     * 所以缓存命中与未命中的结果逐字相同，只是省掉了重复计算。
     */
    private data class MonthGridCache(
        val yearMonth: String,
        val summary: MonthSummary,
        val today: Long,
        val cells: List<CalendarDayCell>,
        val lunarLabels: Map<Long, CalendarUiState.LunarCellLabel>,
    )

    private var monthGridCache: MonthGridCache? = null

    private fun buildUiState(
        summary: MonthSummary,
        liveConflict: EventConflictInfo?,
        savedConflicts: Map<Long, EventConflictInfo>,
    ): CalendarUiState {
        val yearMonth = _currentYearMonth.value
        val today = _today.value
        // 月网格缓存：冲突信息变化时直接复用，不重算 42 格与 42 次农历换算
        val cached = monthGridCache
        val grid = if (
            cached != null &&
            cached.yearMonth == yearMonth &&
            cached.summary == summary &&
            cached.today == today
        ) {
            cached
        } else {
            val cells = generateMonthCells(yearMonth, summary, today)
            // Phase 8 Sub-step 9 Step 5：农历角标一次性生成 42 格的 label
            val lunarLabels = cells.associate { cell ->
                cell.date to buildLunarLabel(cell.date)
            }
            MonthGridCache(yearMonth, summary, today, cells, lunarLabels)
                .also { monthGridCache = it }
        }
        return CalendarUiState(
            yearMonth = yearMonth,
            monthCells = grid.cells,
            summary = summary,
            today = today,
            viewType = _viewType.value,
            selectedDate = _selectedDate.value,
            liveConflictInfo = liveConflict,
            savedConflictsByEventId = savedConflicts,
            monthLunarLabels = grid.lunarLabels,
        )
    }

    /**
     * Phase 8 Sub-step 9 Step 5：计算单个 cell 的农历角标。
     *
     * - 用 [LunarCalendar.displayLabel] 拿到最终要显示的字符串
     * - 用 [LunarCalendar.toLunarDate] 看是否有节日，决定是否走 tertiary 高亮
     */
    private fun buildLunarLabel(dateMillis: Long): CalendarUiState.LunarCellLabel {
        val lunarDate = lunarCalendar.toLunarDate(dateMillis)
        val isFestival = lunarDate.festivals.isNotEmpty() || lunarDate.solarFestivals.isNotEmpty()
        return CalendarUiState.LunarCellLabel(
            text = lunarCalendar.displayLabel(lunarDate),
            isFestival = isFestival,
        )
    }

    /**
     * Phase 8 Sub-step 9 Step 4.2：构造 selectedDayDetail 中每个 event 的冲突 map
     *
     * 规则：
     * - weekNumber == null（无学期 / 学期外）→ emptyMap
     * - 串行调用 detectSavedConflict(event)：单日 events ≤ 10，串行开销可接受
     * - event.id <= 0 跳过（理论上 DayDetail.events 都是已保存的，但防御性过滤）
     */
    private suspend fun buildSavedConflicts(detail: DayDetail): Map<Long, EventConflictInfo> {
        if (detail.weekNumber == null) return emptyMap()
        val map = mutableMapOf<Long, EventConflictInfo>()
        for (event in detail.events) {
            if (event.id > 0L) {
                map[event.id] = detectSavedConflict(event)
            }
        }
        return map
    }

    companion object {
        /**
         * 生成当月 6×7 = 42 个 cell（含上下月占位）
         *
         * 算法：
         * 1. 当月第一天
         * 2. 找出当月第一天是星期几（1=周一, 7=周日）
         * 3. 从「本周一」开始往前推 (dayOfWeek - 1) 天 = 网格第一格
         * 4. 一共 42 格
         */
        internal fun generateMonthCells(
            yearMonth: String,
            summary: MonthSummary,
            today: Long,
        ): List<CalendarDayCell> {
            val (year, month) = DateUtils.parseYearMonth(yearMonth)
            val zone = java.time.ZoneId.systemDefault()
            val firstDay = java.time.LocalDate.of(year, month, 1)
            // dayOfWeek 1=周一, 7=周日（ISO）
            val firstDayDow = firstDay.dayOfWeek.value
            // 网格第一格 = 当月第一天的本周一 = firstDay - (firstDayDow - 1) 天
            val gridStart = firstDay.minusDays((firstDayDow - 1).toLong())
            val cells = mutableListOf<CalendarDayCell>()
            val currentMonthValue = month
            for (i in 0 until 42) {
                val date = gridStart.plusDays(i.toLong())
                val dateMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val daySummary = summary[dateMillis]
                cells.add(
                    CalendarDayCell(
                        date = dateMillis,
                        isCurrentMonth = date.monthValue == currentMonthValue,
                        isToday = dateMillis == today,
                        eventCount = daySummary?.eventCount ?: 0,
                        taskCount = daySummary?.taskCount ?: 0,
                        completedTaskCount = daySummary?.completedTaskCount ?: 0,
                        courseCount = daySummary?.courseCount ?: 0,
                        // Phase 24B：习惯打卡角标
                        habitCount = daySummary?.habitCount ?: 0,
                   items = daySummary?.items.orEmpty(),
                    ),
                )
            }
            return cells
        }

        /**
         * 把 "yyyy-MM" 加/减 deltaMonths，返回新的 "yyyy-MM"
         *
         * 涟宝解读：原 [java.time.YearMonth] 加月后转回字符串，避免月底越界。
         */
        internal fun shiftMonth(yearMonth: String, deltaMonths: Int): String {
            val (year, month) = DateUtils.parseYearMonth(yearMonth)
            val newYm = java.time.YearMonth.of(year, month).plusMonths(deltaMonths.toLong())
            return String.format("%04d-%02d", newYm.year, newYm.monthValue)
        }

        /**
         * Sub-step 4：把指定日期加/减 deltaDays 天，返回新的当天 00:00 时间戳。
         *
         * 用于周/日视图的「上/下一周」「上/下一天」导航。
         */
        internal fun shiftDay(date: Long, deltaDays: Int): Long {
            val zone = java.time.ZoneId.systemDefault()
            val localDate = java.time.Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
            return localDate.plusDays(deltaDays.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        }

        /**
         * Sub-step 4：计算 date 所在周的 [weekStart, weekEndExclusive)
         * - weekStart：本周一 00:00 时间戳
         * - weekEndExclusive：下周一 00:00 时间戳（不包含）
         *
         * 周起始日遵循 [DateUtils.WEEK_START_DAY_OF_WEEK] = 周一
         */
        internal fun computeWeekRange(date: Long): Pair<Long, Long> {
            val zone = java.time.ZoneId.systemDefault()
            val localDate = java.time.Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
            // dayOfWeek: 1=周一, 7=周日（ISO）
            val dow = localDate.dayOfWeek.value
            val weekStart = localDate.minusDays((dow - 1).toLong())
                .atStartOfDay(zone).toInstant().toEpochMilli()
            val weekEndExclusive = localDate.plusDays((7 - dow).toLong())
                .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return weekStart to weekEndExclusive
        }

        /**
         * Sub-step 4：根据 [anchorDate] 所在周生成 7 个 [CalendarDayCell]
         *
         * - 顺序：周一 → 周日
         * - isCurrentMonth：周视图不分上下月，全设为 true（避免 UI 误判）
         * - 取 [summary] 里的当日计数作为徽章数据
         */
        internal fun generateWeekCells(
            anchorDate: Long,
            summary: MonthSummary,
            today: Long,
        ): List<CalendarDayCell> {
            val (weekStart, _) = computeWeekRange(anchorDate)
            val zone = java.time.ZoneId.systemDefault()
            val start = java.time.Instant.ofEpochMilli(weekStart).atZone(zone).toLocalDate()
            return (0 until 7).map { i ->
                val date = start.plusDays(i.toLong())
                val dateMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val daySummary = summary[dateMillis]
                CalendarDayCell(
                    date = dateMillis,
                    isCurrentMonth = true,
                    isToday = dateMillis == today,
                    eventCount = daySummary?.eventCount ?: 0,
                    taskCount = daySummary?.taskCount ?: 0,
                    courseCount = daySummary?.courseCount ?: 0,
                )
            }
        }
    }
}
