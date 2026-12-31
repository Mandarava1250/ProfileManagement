package com.example.personalassistant.feature.timetable.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.core.utils.DateUtils
// Phase 30 P6.4：把课表生成成日历事件。
//
// ⚠️ 这里依赖的是**课表侧的端口接口**，不是日历侧的实现 ——
// 端口定义在使用方（课表），实现与绑定都在提供方（日历），
// 于是整个模块里只有 calendar → timetable 这一个依赖方向。
// 见 [com.example.personalassistant.feature.timetable.domain.CourseEventGenerator]。
import com.example.personalassistant.feature.timetable.domain.CourseEventGenerator
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseConflict
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.domain.util.clampWeekNumber
import com.example.personalassistant.feature.timetable.domain.util.semesterTotalWeeks
import com.example.personalassistant.feature.timetable.domain.util.toLocalStartOfDayMillis
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.usecase.CourseConflictException
import com.example.personalassistant.feature.timetable.domain.usecase.CreateSemesterUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.DeleteCourseUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ExportTimetableTextUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ObserveCourseSessionExceptionsUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ObserveCurrentSemesterUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ObserveTimeSlotScheduleUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.RecordCourseSessionExceptionUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.RemoveCourseSessionExceptionUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ResetTimeSlotScheduleUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.SaveTimeSlotScheduleUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.SwitchSemesterUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.UpsertCourseUseCase
import com.example.personalassistant.service.reminder.CourseReminderRescheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

/**
 * 课表主页面 ViewModel
 *
 * 职责：
 *   - 监听学期/课程变化，自动更新 UI 状态
 *   - 计算当前周次（基于 currentSemester.startDate）
 *   - 处理学期切换、课程增删改、冲突提示、删除确认
 */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class TimetableViewModel @Inject constructor(
    private val repository: TimetableRepository,
    private val observeCurrentSemester: ObserveCurrentSemesterUseCase,
    // Phase 30 P6.3：停课 / 改期（调课）—— 课表要把这些例外叠加到正常规则上
    private val observeCourseSessionExceptions: ObserveCourseSessionExceptionsUseCase,
    // Phase 31 3.1：**写入**例外（停课 / 改期）—— 走用例层，日期在那儿统一归一化
    private val recordCourseSessionException: RecordCourseSessionExceptionUseCase,
    // Phase 31 3.1：撤销例外（「取消例外」）
    private val removeCourseSessionException: RemoveCourseSessionExceptionUseCase,
    private val upsertCourseUseCase: UpsertCourseUseCase,
    private val deleteCourseUseCase: DeleteCourseUseCase,
    private val switchSemesterUseCase: SwitchSemesterUseCase,
    private val createSemesterUseCase: CreateSemesterUseCase,
    private val observeTimeSlotSchedule: ObserveTimeSlotScheduleUseCase,
    private val saveTimeSlotSchedule: SaveTimeSlotScheduleUseCase,
    private val resetTimeSlotSchedule: ResetTimeSlotScheduleUseCase,
    // Phase 30 P6.4：把当前学期的课一键生成成日历事件（端口，实现在日历侧）
    private val courseEventGenerator: CourseEventGenerator,
    // Phase 30 P8：课表 → 纯文本（分享用）
    private val exportTimetableTextUseCase: ExportTimetableTextUseCase,
    private val courseReminderRescheduler: CourseReminderRescheduler,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    /** 用户手动选择的周次；null 表示跟随 currentSemester 自动计算 */
    private val _manualWeekNumber = MutableStateFlow<Int?>(null)

    /** 当前学期的总周数 —— 翻周时用来钳边界 */
    private val _totalWeeks = MutableStateFlow(0)

    /** 用户手动选择的学期；null 表示跟随 currentSemester */
    private val _manualSemesterName = MutableStateFlow<String?>(null)

    private val _errorMessage = MutableStateFlow<String?>(null)
    /**
     * 待确认的课程冲突（Phase 28）
     *
     * 存整个 [CourseConflict]：同门课两个课时互相重叠这种冲突
     * **只存在于** [CourseConflict.internalOverlaps] 里，
     * 只留 `newCourse` 的话这层信息在 UI 上就丢了。
     */
    private val _pendingConflict = MutableStateFlow<CourseConflict?>(null)
    private val _showDeleteConfirmId = MutableStateFlow<Long?>(null)

    val uiState: StateFlow<TimetableUiState> = combine(
        observeCurrentSemester(),
        repository.observeAllSemesters(),
        _manualSemesterName,
        observeTimeSlotSchedule(),
    ) { current, allSemesters, manual, timeSlots ->
        TimetableUiState(
            semesters = allSemesters,
            currentSemester = current,
            timeSlotSchedule = timeSlots,
            isLoading = false,
        ) to Triple(current, allSemesters, manual)
    }
        .flatMapLatest { (initial, triple) ->
            val (current, allSemesters, manual) = triple
            val selectedName = manual ?: current?.name
            if (selectedName == null) {
                flowOf(initial)
            } else {
                combine(
                    // Phase 28：课程流改走「课程 + 全部课时」。
                    // observeCoursesWithSessions 返回的每门课都带上了自己的课时列表
                    // （没有课时记录的老数据用主时段镜像兜底出一个），下面摊平成课时块。
                    repository.observeCoursesWithSessions(selectedName),
                    _manualWeekNumber,
                    // Phase 30 P6.3：例外流（停课 / 改期）—— 记一条调课，课表立刻重画
                    observeCourseSessionExceptions(),
                ) { allCourses, manualWeek, exceptions ->
                    val effectiveSemester = allSemesters.firstOrNull { it.name == selectedName }
                    val totalWeeks = effectiveSemester?.let { semesterTotalWeeks(it) } ?: 0
                    // 同步给 selectWeek 用（翻周钳边界）
                    _totalWeeks.value = totalWeeks
                    val rawWeek = manualWeek ?: effectiveSemester?.let {
                        DateUtils.currentWeekNumber(it.startDate)
                    } ?: 0
                    // 课表页面只展示学期内的有效周：1..totalWeeks。
                    // 开学前落在第 1 周、结课后落在最后一周，左右滑也不会出现范围外的页面。
                    val weekNumber = if (totalWeeks <= 0) 0 else rawWeek.coerceIn(1, totalWeeks)
                    // Phase 30 P6.3：学期开始日 → 例外是按**具体日期**定义的，
                    // 而课表是按**周次**渲染的 —— 这里把学期开始日交给 toCourseSlots，
                    // 由它用「学期开始日 + (周次 - 1) 周 + 星期几」换算出这一周的真实日期。
                    //
                    // ⚠️ 没有学期（effectiveSemester == null）时传 null → 不应用例外，保持原行为。
                    val semesterStartDate = effectiveSemester?.startDate?.let {
                        SemesterDateResolver.toLocalDate(it)
                    }
                    // 一个课时 = 一个块：先按周次过滤课程，再把每门课摊平成它的各个课时。
                    val activeSlots = allCourses.toCourseSlots(weekNumber, semesterStartDate, exceptions)
                    initial.copy(
                        currentSemester = effectiveSemester,
                        currentWeekNumber = weekNumber,
                        totalWeeks = totalWeeks,
                        // manualWeek 为 null = 没手动翻过周 = 跟着真实本周走。
                        isCurrentWeek = manualWeek == null,
                        slots = activeSlots,
                    )
                }
            }
        }
        .combine(_errorMessage) { state, err -> state.copy(errorMessage = err) }
        .combine(_pendingConflict) { state, pending -> state.copy(pendingConflict = pending) }
        .combine(_showDeleteConfirmId) { state, id -> state.copy(showDeleteConfirmId = id) }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TimetableUiState(),
        )

    // ===== 用户事件 =====

    /** 切换学期 */
    fun switchSemester(name: String) {
        viewModelScope.launch {
            runCatching { switchSemesterUseCase(name) }
                .onFailure { _errorMessage.value = it.message }
        }
    }

    /** 切换显示的周次（手动模式） */
    fun selectWeek(weekNumber: Int) {
        val total = _totalWeeks.value
        if (total <= 0) return
        _manualWeekNumber.value = weekNumber.coerceIn(1, total)
    }

    /** 回到当前周 */
    fun jumpToCurrentWeek() {
        _manualWeekNumber.value = null
    }

    /**
     * Phase 30 P6.4：把当前学期的课一键生成成日历事件
     *
     * @param overwrite true = 覆盖模式（先删掉这几门课已有的事件再重写）——
     *   课表改了（加了一节课时 / 改了时间）但事件还是旧的，就得用覆盖才能反映出来
     */
    fun generateCalendarEvents(overwrite: Boolean = false) {
        viewModelScope.launch {
            val semesterName = uiState.value.currentSemester?.name
            if (semesterName == null) {
                _errorMessage.value = "没有当前学期，无法生成日历事件"
                return@launch
            }
            runCatching {
                // 具体怎么展开、怎么去重、写到哪张表 —— 日历侧的事。
                // 这里只调端口拿三个计数回来。
                courseEventGenerator.generate(semesterName, overwrite)
            }.onSuccess { result ->
                _errorMessage.value = if (overwrite) {
                    buildString {
                        append("已覆盖生成 ${result.created} 个日历事件")
                        if (result.overwritten > 0) append("（替换掉 ${result.overwritten} 个旧事件）")
                    }
                } else {
                    buildString {
                        append("已生成 ${result.created} 个日历事件")
                        if (result.skipped > 0) append("，跳过 ${result.skipped} 个（已存在）")
                    }
                }
            }.onFailure {
                _errorMessage.value = it.message ?: "生成日历事件失败"
            }
        }
    }

    // ==================== Phase 26：双视图 ====================

    /**
     * 当前视图（时间线 / 整周网格）。
     *
     * 走**独立** StateFlow 而不是塞进 `uiState`：那条 combine 里有 `flatMapLatest`，
     * 往里塞新字段会牵动整个订阅链重建。视图类型是纯 UI 状态，
     * 也不需要跟着数据库变化重算，单独一条成本最低。
     */
    private val _viewType = MutableStateFlow(TimetableViewType.TIMELINE)
    val viewType: StateFlow<TimetableViewType> = _viewType.asStateFlow()

    fun setViewType(type: TimetableViewType) {
        _viewType.value = type
    }

    /**
     * 时间线视图当前选中的星期（1..7）。
     *
     * 独立 StateFlow，同上。
     */
    private val _selectedDay = MutableStateFlow(java.time.LocalDate.now().dayOfWeek.value)
    val selectedDay: StateFlow<Int> = _selectedDay.asStateFlow()

    fun selectDay(day: Int) {
        _selectedDay.value = day.coerceIn(1, 7)
    }

    /** 保存课程（含冲突处理：抛 CourseConflictException 时进入"是否强制"分支） */
    fun saveCourse(course: Course, force: Boolean = false) {
        viewModelScope.launch {
            try {
                // Phase 31 2.5：weekNumber 传 null —— 按**周次规则相交**判冲突。
                //
                // ⚠️ 这里**故意不传**当前显示周（`currentWeekNumber`）：
                // 一门课是**整个学期**生效的，「1-16 周」的课在第 9 周也会上。
                // 按当前周收窄的话，「这周不撞、别的周撞」的冲突会被**漏掉** ——
                // 用户存进去以后，第 9 周真的撞了却没人提醒过他。
                //
                // 宁可多报一次（用户可以在冲突框里选「仍然保存」），
                // 也不要漏报 —— 漏报出来的双排课，用户要到上课那天才发现。
                //
                // 命中的具体周次会带在冲突明细里（`SessionConflict.conflictingWeeks`），
                // UI 会告诉用户「第 9-16 周冲突」。
                upsertCourseUseCase(course, force = force, weekNumber = null)
                _pendingConflict.value = null
            } catch (e: CourseConflictException) {
                // 整个冲突对象带上去：跨课程冲突（哪个课时撞了谁）+ 同课程内部课时重叠
                _pendingConflict.value = e.conflict
            } catch (e: Exception) {
                _errorMessage.value = e.message
            }
        }
    }

    /** 用户已确认冲突，确认强制保存 */
    fun confirmSaveWithConflict() {
        val pending = _pendingConflict.value ?: return
        // 强制保存的是「冲突里那份课程」—— 它带着用户刚编辑的课时列表
        saveCourse(pending.newCourse, force = true)
    }

    /** 取消冲突对话框 */
    fun dismissConflictDialog() {
        _pendingConflict.value = null
    }

    /** 请求删除课程（先弹出确认） */
    fun requestDelete(id: Long) {
        _showDeleteConfirmId.value = id
    }

    /** 用户确认删除 */
    fun confirmDelete() {
        val id = _showDeleteConfirmId.value ?: return
        viewModelScope.launch {
            runCatching { deleteCourseUseCase(id) }
                .onFailure { _errorMessage.value = it.message }
            _showDeleteConfirmId.value = null
        }
    }

    /** 取消删除 */
    fun dismissDeleteConfirm() {
        _showDeleteConfirmId.value = null
    }

    /** 清空错误消息（Snackbar 显示完成后调用） */
    fun clearError() {
        _errorMessage.value = null
    }

    // ==================== Phase 30 P8：分享课表 ====================

    /**
     * 待分享的课表文本（一次性信号）
     *
     * 走**独立** StateFlow 而不是塞进 `uiState` —— 理由同 [viewType]：
     * `uiState` 那条链里有 `flatMapLatest`，往里塞新字段会牵动整个订阅链重建。
     * 分享文本也不是「跟着数据库变化重算」的状态，是用户点一下才产出的一个结果。
     *
     * UI 侧消费完要调 [clearShareText] 清空 —— 否则旋转屏幕会重新弹一次分享面板。
     */
    private val _shareText = MutableStateFlow<String?>(null)
    val shareText: StateFlow<String?> = _shareText.asStateFlow()

    /**
     * 分享当前学期的课表
     *
     * - 分享的是**整个学期**的课表规则（不是当前这一周）
     * - 没有学期 → 报错走 Snackbar（errorMessage 那条通道）
     */
    fun shareTimetable() {
        viewModelScope.launch {
            val semesterName = uiState.value.currentSemester?.name
            if (semesterName == null) {
                _errorMessage.value = "没有当前学期，无法分享课表"
                return@launch
            }
            runCatching { exportTimetableTextUseCase(semesterName) }
                .onSuccess { text -> _shareText.value = text }
                .onFailure { _errorMessage.value = it.message ?: "生成课表文本失败" }
        }
    }

    /** 分享文本已被 UI 消费（清空信号，避免重建时重放） */
    fun clearShareText() {
        _shareText.value = null
    }

    /**
     * 待复制到剪贴板的课表文本（一次性信号）
     *
     * 与 [_shareText] 分开成两条流，而不是「一条流 + 一个动作枚举」：
     * 两条流各自只有一个消费者，UI 侧就是两个各自独立、互不干扰的
     * `LaunchedEffect`，不用判断「这次该分享还是该复制」。
     */
    private val _clipboardText = MutableStateFlow<String?>(null)
    val clipboardText: StateFlow<String?> = _clipboardText.asStateFlow()

    /**
     * 把当前学期的课表复制到剪贴板
     *
     * ⚠️ 复制的是**纯文本**，不是文件 —— 课表本身就是给人看的文本，
     * 粘进聊天框 / 备忘录直接能看，不需要先存成文件再打开。
     */
    fun copyTimetableToClipboard() {
        viewModelScope.launch {
            val semesterName = uiState.value.currentSemester?.name
            if (semesterName == null) {
                _errorMessage.value = "没有当前学期，无法复制课表"
                return@launch
            }
            runCatching { exportTimetableTextUseCase(semesterName) }
                .onSuccess { text -> _clipboardText.value = text }
                .onFailure { _errorMessage.value = it.message ?: "生成课表文本失败" }
        }
    }

    /** 剪贴板文本已被 UI 消费（清空信号，避免重建时重放） */
    fun clearClipboardText() {
        _clipboardText.value = null
    }

    /**
     * UI 层发起分享失败时回传错误（走 Snackbar 那条通道）
     *
     * @param message 失败原因
     */
    fun reportShareFailure(message: String) {
        _errorMessage.value = message
    }

    /**
     * 新建一个学期（UI 弹窗提交时调用）。
     *
     * - name 必填，startDate/endDate 接受 epoch millis
     * - makeCurrent=true：新建后自动成为当前学期，并把手动选学期状态清空
     *   （让观察流自然切到新学期）
     * - 失败（空 name / 日期非法）→ errorMessage 走 Snackbar
     */
    fun addSemester(name: String, startDate: Long, endDate: Long, makeCurrent: Boolean = true) {
        viewModelScope.launch {
            runCatching { createSemesterUseCase(name, startDate, endDate, makeCurrent) }
                .onSuccess {
                    if (makeCurrent) {
                        _manualSemesterName.value = null
                    }
                }
                .onFailure { _errorMessage.value = it.message }
        }
    }

    // ===== 课时表 =====

    /**
     * 保存课时表（编辑对话框提交时调用）。
     *
     * - 校验：依赖 [TimeSlotSchedule] / [Period] init，非法值会抛 IllegalArgumentException
     * - 持久化：DataStore 写入后 uiState 走 `observeTimeSlotSchedule` 自动重发，
     *   TimetableGrid 立刻按新课时表重新算行高
     */
    fun saveTimeSlots(schedule: TimeSlotSchedule) {
        viewModelScope.launch {
            runCatching { saveTimeSlotSchedule.invoke(schedule) }
                .onFailure { _errorMessage.value = it.message }
        }
    }

    /**
     * 重置为内置默认 12 节课时表。
     */
    fun resetTimeSlots() {
        viewModelScope.launch {
            runCatching { resetTimeSlotSchedule.invoke() }
                .onFailure { _errorMessage.value = it.message }
        }
    }

    // ==================== Phase 31 3.1：停课 / 改期 ====================

    /**
     * 这节课在 [date] 停课（那天不上）
     *
     * ## 为什么写完不用手动刷新
     *
     * 课表页的状态是 `combine(课程流, 周次, 例外流)` ——
     * 例外流是 Room 的 observe 流，写库后**自动重发**，
     * `toCourseSlots` 重算一遍，课表立刻重画。
     * 所以这里**不需要**再调一次刷新（也没有「刷新」这个动作可调）。
     *
     * ## 日期口径
     *
     * [date] 传的是**本地日期**；这里先折成「当天 00:00 的毫秒」，
     * 用例层还会再归一化一次（幂等）—— 双保险，避免将来有人绕过用例层调用。
     */
    fun suspendSession(courseId: Long, date: LocalDate) {
        viewModelScope.launch {
            runCatching {
                recordException(
                    courseId = courseId,
                    date = date,
                    type = CourseSessionExceptionType.SUSPENDED,
                )
            }.onFailure { _errorMessage.value = it.message ?: "停课失败" }
        }
    }

    /**
     * 把这节课改期到 [movedToDate]
     *
     * @param movedStartTime 新时段开始（当天分钟数 0-1439）；null = 沿用原时段
     * @param movedEndTime 新时段结束；null = 沿用原时段
     *
     * ## 「沿用原时段」是怎么实现的
     *
     * 传 null 即可 —— 底层 `CourseSessionExceptionApplier` 对 `movedStartTime == null`
     * 的处理正是「回落到锚课时的时段」。
     * 显式写死反而会让「改期到同一天、只挪时间」和「改期到别的日子」两件事
     * 在数据上分不出来。
     */
    fun moveSession(
        courseId: Long,
        date: LocalDate,
        movedToDate: LocalDate,
        movedStartTime: Int? = null,
        movedEndTime: Int? = null,
    ) {
        viewModelScope.launch {
            runCatching {
                recordException(
                    courseId = courseId,
                    date = date,
                    type = CourseSessionExceptionType.MOVED,
                    movedToDate = movedToDate,
                    movedStartTime = movedStartTime,
                    movedEndTime = movedEndTime,
                )
            }.onFailure { _errorMessage.value = it.message ?: "改期失败" }
        }
    }

    /**
     * 撤销一条例外（「取消例外」）
     *
     * 撤销后那天**回到正常规则** —— 例外只覆盖那一天，不改动课程本身。
     */
    fun cancelException(exceptionId: Long) {
        viewModelScope.launch {
            runCatching { removeCourseSessionException(exceptionId) }
                .onSuccess {
                    runCatching { courseReminderRescheduler.rescheduleAll(_manualSemesterName.value) }
                }
                .onFailure { _errorMessage.value = it.message ?: "取消例外失败" }
        }
    }

    /**
     * 记一条例外（内部方法）
     *
     * 走 [RecordCourseSessionExceptionUseCase] —— 那里是**唯一的写入路径**，
     * 日期归一化也在那里做。这里只负责把 [LocalDate] 折成毫秒。
     */
    private suspend fun recordException(
        courseId: Long,
        date: LocalDate,
        type: CourseSessionExceptionType,
        movedToDate: LocalDate? = null,
        movedStartTime: Int? = null,
        movedEndTime: Int? = null,
    ) {
        recordCourseSessionException(
            courseId = courseId,
            date = toLocalStartOfDayMillis(date),
            type = type,
            movedToDate = movedToDate?.let { toLocalStartOfDayMillis(it) },
            movedStartTime = movedStartTime,
            movedEndTime = movedEndTime,
        )
        runCatching { courseReminderRescheduler.rescheduleAll(_manualSemesterName.value) }
    }
}
