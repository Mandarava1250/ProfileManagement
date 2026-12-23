package com.example.personalassistant.feature.timetable.presentation.record

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.R
import com.example.personalassistant.core.academic.CourseRecordDefaults
import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.core.academic.GpaRuleProvider
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.repository.CourseRecordRepository
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.usecase.CourseRecordStatistics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 成绩记录页 ViewModel
 *
 * ## 为什么「对比」在这里算而不是在 Composable 里算
 *
 * 对比要同时用到「记录列表」和「当前 GPA 规则」，两者都会变：
 * 规则是**响应式**的（用户在「我」页把学校从 4.0 制改成 5.0 制，
 * 这里的绩点差要立刻跟着重算）。
 * 把计算放进 ViewModel，UI 就只负责画 —— 重组时不会重复跑一遍公式。
 *
 * ## 公式一律走 [CourseRecordStatistics]
 *
 * 初学 / 现有的挑选口径、绩点的实时换算，都在那个纯函数对象里。
 * 这里**不重写一遍** —— 口径一散开，两处就会慢慢跑偏。
 */
@HiltViewModel
class CourseRecordViewModel @Inject constructor(
    private val recordRepository: CourseRecordRepository,
    private val timetableRepository: TimetableRepository,
    private val gpaRuleProvider: GpaRuleProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CourseRecordUiState())
    val uiState: StateFlow<CourseRecordUiState> = _uiState.asStateFlow()

    /** 当前课程 id（initialize 之后才有值） */
    private var courseId: Long = 0L

    /** initialize 只跑一次 —— Compose 的 LaunchedEffect 在重组时不会重复触发，但保险起见 */
    private var initialized: Boolean = false

    /** 当前 GPA 规则（绩点差按它实时换算） */
    private var gpaRule: GpaRule = GpaRule.DEFAULT

    /** 课程自己的学分 —— 新增记录时当默认学分 */
    private var defaultCredit: Double? = null

    init {
        // 规则变了 → 对比卡片里的绩点差要重算
        viewModelScope.launch {
            gpaRuleProvider.observeCurrentGpaRule().collect { rule ->
                gpaRule = rule
                _uiState.update { it.copy(gpaRule = rule) }
                refreshComparison(_uiState.value.records)
            }
        }
    }

    /**
     * 载入页面
     *
     * @param courseId 课程 id（来自导航参数）
     */
    fun initialize(courseId: Long) {
        if (initialized) return
        initialized = true
        this.courseId = courseId
        viewModelScope.launch {
            val course = timetableRepository.getCourseById(courseId)
            defaultCredit = course?.credit
            _uiState.update {
                it.copy(
                    isLoading = true,
                    courseId = courseId,
                    courseName = course?.name.orEmpty(),
                )
            }
            recordRepository.observeRecordsByCourse(courseId).collect { list ->
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        records = list.sortedWith(
                            compareByDescending<CourseRecord> { it.recordedAt }.thenByDescending { it.id },
                        ),
                        comparison = comparisonOf(list),
                    )
                }
            }
        }
    }

    // ===== 编辑器 =====

    /** 新增一条记录（默认类型「初学」，默认学分取课程学分） */
    fun openCreate() {
        _uiState.update {
            it.copy(
                editor = CourseRecordEditorState(
                    creditText = defaultCredit?.let { c -> formatDecimal(c) }.orEmpty(),
                    recordedAt = System.currentTimeMillis(),
                    type = CourseRecordType.INITIAL,
                ),
                errorMessage = null,
            )
        }
    }

    /** 修改一条记录 */
    fun openEdit(record: CourseRecord) {
        _uiState.update {
            it.copy(
                editor = CourseRecordEditorState(
                    id = record.id,
                    scoreText = formatDecimal(record.score),
                    creditText = formatDecimal(record.credit),
                    type = record.type ?: CourseRecordType.INITIAL,
                    recordedAt = record.recordedAt,
                    note = record.note.orEmpty(),
                ),
                errorMessage = null,
            )
        }
    }

    /** 关掉编辑器 */
    fun dismissEditor() = _uiState.update { it.copy(editor = null) }

    fun updateScoreText(value: String) = _uiState.update { state ->
        state.copy(editor = state.editor?.copy(scoreText = value, scoreError = null))
    }

    fun updateCreditText(value: String) = _uiState.update { state ->
        state.copy(editor = state.editor?.copy(creditText = value, creditError = null))
    }

    fun updateType(value: CourseRecordType) = _uiState.update { state ->
        state.copy(editor = state.editor?.copy(type = value))
    }

    fun updateRecordedAt(value: Long) = _uiState.update { state ->
        state.copy(editor = state.editor?.copy(recordedAt = value))
    }

    fun updateNote(value: String) = _uiState.update { state ->
        state.copy(editor = state.editor?.copy(note = value))
    }

    /**
     * 保存编辑器里的记录
     *
     * ## 校验不通过**不写库**
     *
     * 分数必须在 0~100（[CourseRecord] 的构造器本身也会 `require`，但那时已经在
     * 写库路径上了 —— 抛异常比「不写 + 给提示」糟糕得多）。
     * 所以这里先校验、先给提示，**只有全部合法才落库**。
     */
    fun save() {
        val editor = _uiState.value.editor ?: return
        val score = editor.scoreText.trim().toDoubleOrNull()
        val credit = editor.creditText.trim().toDoubleOrNull()

        val scoreError = when {
            editor.scoreText.isBlank() -> R.string.course_record_error_score_empty
            score == null -> R.string.course_record_error_score_not_number
            // ⚠️ `score in 0.0..100.0` 这类范围判定**挡不住 NaN** ——
            // NaN 的任何比较都是 false，于是「不是数字」和「超出范围」两条都判不出来，
            // NaN 会一路落库。而 `isFinite()` 能同时挡掉 NaN 与 Infinity。
            !score.isFinite() || score < 0.0 || score > 100.0 -> R.string.course_record_error_score_range
            else -> null
        }
        val creditError = when {
            editor.creditText.isBlank() -> R.string.course_record_error_credit_empty
            // 同上：credit 只判 `== null || < 0.0` 时，NaN 和 Infinity 都能溜过去
            credit == null || !credit.isFinite() || credit < 0.0 ->
                R.string.course_record_error_credit_invalid
            else -> null
        }
        if (scoreError != null || creditError != null) {
            _uiState.update {
                it.copy(editor = editor.copy(scoreError = scoreError, creditError = creditError))
            }
            return
        }

        viewModelScope.launch {
            val semester = courseSemester()
            runCatching {
                recordRepository.upsertRecord(
                    CourseRecord(
                        id = editor.id,
                        courseId = courseId,
                        semester = semester,
                        score = score ?: 0.0,
                        credit = credit ?: 0.0,
                        type = editor.type,
                        recordedAt = editor.recordedAt,
                        note = editor.note.trim().ifBlank { null },
                    ),
                )
            }.onSuccess {
                _uiState.update { it.copy(editor = null, errorMessage = null) }
            }.onFailure { t ->
                _uiState.update { it.copy(errorMessage = t.message ?: "保存失败") }
            }
        }
    }

    // ===== 删除 =====

    /** 请求删除（等用户确认） */
    fun requestDelete(record: CourseRecord) = _uiState.update { it.copy(pendingDelete = record) }

    /** 取消删除 */
    fun cancelDelete() = _uiState.update { it.copy(pendingDelete = null) }

    /** 确认删除 */
    fun confirmDelete() {
        val target = _uiState.value.pendingDelete ?: return
        _uiState.update { it.copy(pendingDelete = null) }
        viewModelScope.launch {
            runCatching { recordRepository.deleteRecord(target.id) }
                .onFailure { t ->
                    _uiState.update { it.copy(errorMessage = t.message ?: "删除失败") }
                }
        }
    }

    // ===== 内部 =====

    /**
     * 算出「初学 vs 现有」的对比状态
     *
     * 三种状态（无记录 / 只有一条 / 可以比）分开表达，
     * 这样 UI 能给出**明确的中文状态**，而不是笼统的「暂无」或拿 0 冒充。
     */
    private fun comparisonOf(records: List<CourseRecord>): CourseRecordComparisonState = when {
        records.isEmpty() -> CourseRecordComparisonState.NoRecord
        records.size == 1 -> CourseRecordComparisonState.SingleRecord
        else -> CourseRecordStatistics.compareInitialAndCurrent(records, gpaRule)
            ?.let { CourseRecordComparisonState.Comparable(it) }
            ?: CourseRecordComparisonState.SingleRecord
    }

    /** 规则变了 → 用同一批记录重算对比 */
    private fun refreshComparison(records: List<CourseRecord>) {
        _uiState.update { it.copy(comparison = comparisonOf(records)) }
    }

    /**
     * 记录所属的学期（**快照**）
     *
     * 课程没归学期时用 [CourseRecordDefaults.UNKNOWN_SEMESTER] ——
     * `course_records.semester` 是 NOT NULL 列，不能留空。
     */
    private suspend fun courseSemester(): String =
        timetableRepository.getCourseById(courseId)?.semester?.takeIf { it.isNotBlank() }
            ?: CourseRecordDefaults.UNKNOWN_SEMESTER
}
