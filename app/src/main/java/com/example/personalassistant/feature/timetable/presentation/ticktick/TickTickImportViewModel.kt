package com.example.personalassistant.feature.timetable.presentation.ticktick

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.feature.timetable.domain.model.CourseConflict
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.ticktick.TickTickCourseParser
import com.example.personalassistant.feature.timetable.domain.ticktick.TickTickImportException
import com.example.personalassistant.feature.timetable.domain.ticktick.TickTickImportPreview
import com.example.personalassistant.feature.timetable.domain.usecase.CourseConflictException
import com.example.personalassistant.feature.timetable.domain.usecase.ImportTickTickCoursesUseCase
import com.example.personalassistant.feature.timetable.domain.usecase.ObserveTimeSlotScheduleUseCase
import com.example.personalassistant.feature.timetable.domain.util.semesterTotalWeeks
import com.example.personalassistant.service.reminder.CourseReminderRescheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * 滴答清单导入页 ViewModel
 *
 * ## 流程
 *
 * 选文件 → 读全文 → 解析 → **预览**（勾选课程 + 选学期）→ 逐门写库 → 重排提醒 → 完成
 *
 * ## 为什么读文件和解析都要挪到 IO 线程
 *
 * 滴答清单导出的 JSON 动辄几百 KB，读它 + `kotlinx.serialization` 解它 + 解析成课时，
 * 全在主线程做的话，选完文件会卡住一整秒 —— 用户只会觉得「这 App 死了」。
 *
 * ## 为什么写库是**逐门**的
 *
 * 冲突检测是逐门的（第 3 门撞了课表里已有的课，前 2 门已经落库了）。
 * 这里也一门一门写，并记下「哪些已经写进去了」——
 * 用户点「仍然导入」时只补写剩下的，不把前面几门重复导一遍。
 */
@HiltViewModel
class TickTickImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: TimetableRepository,
    private val observeTimeSlotSchedule: ObserveTimeSlotScheduleUseCase,
    private val importTickTickCourses: ImportTickTickCoursesUseCase,
    private val reminderRescheduler: CourseReminderRescheduler,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TickTickImportUiState())
    val uiState: StateFlow<TickTickImportUiState> = _uiState.asStateFlow()

    /**
     * 滴答清单导出文件的**原文**
     *
     * 留着它是因为「周次」是相对学期开始日期算出来的 ——
     * 用户换学期时要用新学期的起点重新解析一遍。
     */
    private var rawJson: String? = null

    /**
     * 本次导入**已经写进库**的课程名
     *
     * 冲突是在逐门检测的：第 3 门撞了课表里已有的课时，前 2 门已经落库了。
     * 这时候如果从头再来一遍，前 2 门会被导两次 —— 课表里出现两门「离散数学」。
     * 所以记下「哪些已经写进去了」，重试时跳过它们，只补写剩下的。
     *
     * 用课程名当 key 是安全的：解析器按标题分组，一次预览里的课程名互不相同。
     */
    private val alreadyImported = mutableSetOf<String>()

    init {
        // 学期列表：持续观察 —— 用户在课表设置里新建学期后，这里会跟着更新
        viewModelScope.launch {
            repository.observeAllSemesters().collect { semesters ->
                _uiState.update { it.copy(semesters = semesters.map { s -> s.name }) }
            }
        }
    }

    // ===== 文件选择 =====

    /**
     * 用户选好了滴答清单导出的 JSON
     *
     * 读文件 + 解析都在 IO 线程；解析失败 / 读不到 → 出错态（提示写给人话）。
     */
    fun onFileSelected(uri: Uri) {
        _uiState.update {
            it.copy(
                stage = TickTickImportStage.PARSING,
                preview = null,
                conflict = null,
                errorMessage = null,
                importedCourseCount = 0,
                importedSessionCount = 0,
            )
        }
        // 换文件 = 换一批课，之前「已经导进去」的记录作废
        alreadyImported.clear()

        viewModelScope.launch {
            try {
                val json = withContext(Dispatchers.IO) { readText(uri) }
                val schedule = observeTimeSlotSchedule().first()
                val target = currentOrFirstSemester()
                val preview = withContext(Dispatchers.IO) {
                    TickTickCourseParser.parse(
                        backupJson = json,
                        schedule = schedule,
                        semesterStart = target?.startDate?.toLocalDateOrNull(),
                        maxWeek = target?.let { semesterTotalWeeks(it) } ?: DEFAULT_MAX_WEEK,
                    )
                }
                rawJson = json
                _uiState.update { state ->
                    state.copy(
                        stage = TickTickImportStage.PREVIEW,
                        preview = preview,
                        // 默认全选 —— 用户看到的是「识别到 N 门课」，
                        // 取消勾选比逐个勾选省事得多
                        selectedIndices = preview.courses.indices.toSet(),
                        semester = state.semester.ifBlank { target?.name.orEmpty() },
                    )
                }
            } catch (e: TickTickImportException) {
                // 解析器已经把话说得很清楚了（「不是滴答清单导出的 JSON」），直接透出
                _uiState.update {
                    it.copy(
                        stage = TickTickImportStage.ERROR,
                        errorMessage = e.message ?: "这个文件解析不了，不是滴答清单导出的 JSON",
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        stage = TickTickImportStage.ERROR,
                        errorMessage = "读不了这个文件，换一个试试？",
                    )
                }
            }
        }
    }

    // ===== 预览态的操作 =====

    /** 勾选 / 取消勾选某一门课 */
    fun toggleCourse(index: Int) {
        _uiState.update { state ->
            val selected = state.selectedIndices
            state.copy(
                selectedIndices = if (index in selected) selected - index else selected + index,
            )
        }
    }

    /**
     * 选导入到哪个学期
     *
     * ## 为什么要重新解析
     *
     * 「第几周」是相对**学期开始日期**算出来的（解析器拿 `repeatTo` 减学期起点）。
     * 换了学期，第 1 周的起点就变了 —— 不重算的话，导入的周次整体错位。
     * 所以这里用新学期的起点重新解析一遍（原文还在手上，不用重读文件）。
     */
    fun setSemester(name: String) {
        if (name == _uiState.value.semester) return
        _uiState.update { it.copy(semester = name) }

        val json = rawJson ?: return
        viewModelScope.launch {
            runCatching {
                val schedule = observeTimeSlotSchedule().first()
                val semester = repository.observeAllSemesters().first()
                    .firstOrNull { it.name == name }
                withContext(Dispatchers.IO) {
                    TickTickCourseParser.parse(
                        backupJson = json,
                        schedule = schedule,
                        semesterStart = semester?.startDate?.toLocalDateOrNull(),
                        maxWeek = semester?.let { semesterTotalWeeks(it) } ?: DEFAULT_MAX_WEEK,
                    )
                }
            }.onSuccess { preview ->
                _uiState.update { state ->
                    state.copy(
                        preview = preview,
                        // 课程顺序没变，勾选状态按位置保留
                        selectedIndices = state.selectedIndices
                            .intersect(preview.courses.indices.toSet()),
                    )
                }
            }
            // 重新解析失败就保持原样 —— 换个学期不该让整个导入流程崩掉
        }
    }

    // ===== 导入 =====

    /**
     * 把勾选中的课程写进课表
     *
     * @param force true = 忽略时间冲突硬写（用户在「时间冲突」对话框里点了「仍然导入」）
     */
    fun importSelected(force: Boolean = false) {
        val state = _uiState.value
        val preview = state.preview ?: return
        if (state.stage == TickTickImportStage.IMPORTING) return

        val selected = state.selectedIndices.sorted()
            .mapNotNull { preview.courses.getOrNull(it) }
        if (selected.isEmpty()) {
            _uiState.update {
                it.copy(
                    stage = TickTickImportStage.ERROR,
                    errorMessage = "先勾选要导入的课程吧",
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                stage = TickTickImportStage.IMPORTING,
                conflict = null,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            val semesterName = state.semester.ifBlank { null }
            // 颜色起点 = 目标学期里已有几门课 —— 接着往后排，别跟已有课程撞色
            val colorOffset = semesterName
                ?.let { name ->
                    runCatching { repository.observeCoursesBySemester(name).first().size }
                        .getOrDefault(0)
                }
                ?: 0

            selected.forEachIndexed { index, draft ->
                // 已经写进去过的（上次冲突前导完的）直接跳过 —— 别导出两门一样的课
                if (draft.title in alreadyImported) return@forEachIndexed

                try {
                    // 一门一门写：冲突是逐门检测的，写完一门才知道下一门撞不撞
                    val result = importTickTickCourses(
                        drafts = listOf(draft),
                        semester = semesterName,
                        force = force,
                        colorOffset = colorOffset + index,
                    )
                    alreadyImported += draft.title
                    _uiState.update {
                        it.copy(
                            importedCourseCount = it.importedCourseCount + result.courseCount,
                            importedSessionCount = it.importedSessionCount + result.sessionCount,
                        )
                    }
                } catch (e: CourseConflictException) {
                    // 冲突交给 UI：弹「时间冲突」对话框，用户可以选「仍然导入」
                    _uiState.update {
                        it.copy(
                            stage = TickTickImportStage.PREVIEW,
                            conflict = e.conflict.toImportConflict(draft.title),
                        )
                    }
                    return@launch
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            stage = TickTickImportStage.ERROR,
                            errorMessage = e.message ?: "导入失败了，换个文件试试？",
                        )
                    }
                    return@launch
                }
            }

            // 课变了 → 提醒闹钟跟着重排（失败不能影响导入结果）
            runCatching { reminderRescheduler.rescheduleAll(semesterName) }
            _uiState.update { it.copy(stage = TickTickImportStage.DONE) }
        }
    }

    /** 关掉「仍然导入」确认框（用户点「取消」） */
    fun dismissConflict() {
        _uiState.update { it.copy(conflict = null) }
    }

    // ===== 内部 =====

    /**
     * 读 SAF 文件的全文（**必须在 IO 线程**调用）
     *
     * 用 `@ApplicationContext` 而不是 Activity 的 Context ——
     * ViewModel 的生命周期比 Activity 长，持有 Activity 会泄漏。
     */
    private fun readText(uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw TickTickImportException("打不开这个文件，换一个试试？")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /** 当前学期；没有当前学期就退到第一个学期 */
    private suspend fun currentOrFirstSemester() =
        repository.observeCurrentSemester().first()
            ?: repository.observeAllSemesters().first().firstOrNull()

    companion object {
        /** 算不出学期时的兜底周数上限（跟解析器默认值一致） */
        private const val DEFAULT_MAX_WEEK = 20
    }
}

/**
 * 学期开始日期（毫秒）→ [LocalDate]
 *
 * 按**系统时区**换算 —— 项目里其它地方（[com.example.personalassistant.core.utils.DateUtils]）也是这个口径，
 * 不统一的话「第 1 周」的起点会跟课表上显示的对不上。
 */
private fun Long.toLocalDateOrNull(): LocalDate? = runCatching {
    Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()
}.getOrNull()

/**
 * 导入流程的**阶段**
 *
 * 用枚举而不是几个布尔标志 —— 阶段之间是互斥的，
 * `isLoading = true` 且 `isPreview = true` 这种组合在 UI 上没法自圆其说。
 */
enum class TickTickImportStage {
    /** 空闲：还没选文件 */
    IDLE,

    /** 解析中：读文件 + 解析 */
    PARSING,

    /** 预览：识别完了，等用户勾选 / 选学期 */
    PREVIEW,

    /** 导入中：正在写库 */
    IMPORTING,

    /** 导入完成 */
    DONE,

    /** 出错：文件读不到 / 解析不了 / 写库失败 */
    ERROR,
}

/**
 * 滴答清单导入页的 UI 状态
 *
 * @param stage 当前阶段
 * @param preview 解析结果（识别到的课程 + 被跳过的任务）
 * @param selectedIndices 勾选了哪几门（[preview] 里 [com.example.personalassistant.feature.timetable.domain.ticktick.TickTickImportPreview.courses] 的下标）
 * @param semester 导入到哪个学期（空串 = 不指定）
 * @param semesters 全部可选学期
 * @param conflict 时间冲突（非 null 时 UI 弹「仍然导入」）
 * @param importedCourseCount 已经导进去几门课
 * @param importedSessionCount 已经导进去几个课时
 * @param errorMessage 出错时的提示（写给人话）
 */
data class TickTickImportUiState(
    val stage: TickTickImportStage = TickTickImportStage.IDLE,
    val preview: TickTickImportPreview? = null,
    val selectedIndices: Set<Int> = emptySet(),
    val semester: String = "",
    val semesters: List<String> = emptyList(),
    val conflict: TickTickImportConflict? = null,
    val importedCourseCount: Int = 0,
    val importedSessionCount: Int = 0,
    val errorMessage: String? = null,
) {
    /** 勾选了几门课 */
    val selectedCount: Int get() = selectedIndices.size

    /** 现在能不能点「导入」 */
    val canImport: Boolean
        get() = stage == TickTickImportStage.PREVIEW && selectedIndices.isNotEmpty()
}

/**
 * 导入时撞上的**时间冲突**
 *
 * 与「普通错误」的区别：普通错误（文件不对）用户只能重试；
 * 时间冲突是「数据本身合法，但跟课表里已有的课撞了」——
 * 用户有时确实想硬写进去（比如临时调课），所以给它一个「仍然导入」的出口。
 *
 * @param courseName 撞了的是哪门课（导入的那门）
 * @param conflictingCourseNames 撞上了课表里的哪几门
 * @param internalOverlapCount 这门课内部有几处课时自相矛盾
 */
data class TickTickImportConflict(
    val courseName: String,
    val conflictingCourseNames: List<String> = emptyList(),
    val internalOverlapCount: Int = 0,
) {
    /** 冲突摘要（一行话） */
    val summary: String
        get() = buildString {
            if (conflictingCourseNames.isNotEmpty()) {
                append("《")
                append(courseName)
                append("》与已有课程")
                append(conflictingCourseNames.joinToString("、") { "《$it》" })
                append("时间冲突")
            }
            if (internalOverlapCount > 0) {
                if (isNotEmpty()) append("；")
                append("《")
                append(courseName)
                append("》内部有 $internalOverlapCount 处课时重叠")
            }
        }
}

/**
 * 领域层的冲突 → 导入页的冲突
 *
 * 只取 UI 要显示的信息 —— 冲突明细（哪个课时撞了哪个课时）在导入页太啰嗦，
 * 用户要的是「撞了谁」和一个「仍然导入」的出口。
 */
private fun CourseConflict.toImportConflict(courseName: String) = TickTickImportConflict(
    courseName = courseName,
    conflictingCourseNames = conflicts.map { it.name }.distinct(),
    internalOverlapCount = internalOverlaps.size,
)
