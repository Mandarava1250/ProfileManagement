package com.example.personalassistant.feature.me.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.di.DefaultDispatcher
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.me.domain.model.StudentProfile
import com.example.personalassistant.feature.me.domain.repository.StudentProfileRepository
import com.example.personalassistant.feature.me.domain.usecase.CalculateGpaUseCase
import com.example.personalassistant.feature.me.domain.usecase.GpaReverseResult
import com.example.personalassistant.feature.me.domain.usecase.GpaSummary
import com.example.personalassistant.feature.me.domain.usecase.ReverseCalculateGpaUseCase
import com.example.personalassistant.feature.profile.data.local.AccountIds
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.repository.CourseRecordRepository
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.usecase.CourseRecordStatistics
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 「我」页 ViewModel
 *
 * 职责：
 *  - 聚合 student profile + 当前学期 + 全部课程 → 暴露 UiState
 *  - GPA 由 [CalculateGpaUseCase] 计算（自动排除当前学期）
 *  - 编辑"目标 GPA / 个人陈述 / GPA 规则"即时 upsert
 *  - GF 反推：把"已修学分 + 现有 GPA + 未来学分 + 目标 GPA"喂给 [ReverseCalculateGpaUseCase]
 *  - Phase 30：把**成绩记录**接进 GPA，并算出加权平均分 / 加权绩点
 *
 * 当前只支持默认账户（[AccountIds.DEFAULT_ACCOUNT_ID]）；多账户下需要替换为 Hilt-provided
 * CurrentAccountRepository.flow。
 */
@HiltViewModel
class MeViewModel @Inject constructor(
    private val profileRepository: StudentProfileRepository,
    timetableRepository: TimetableRepository,
    private val calculateGpa: CalculateGpaUseCase,
    private val reverseCalculateGpa: ReverseCalculateGpaUseCase,
    // Phase 30：成绩记录（`course_records`）—— 加权统计与「记录优先」的 GPA 都要它
    private val courseRecordRepository: CourseRecordRepository,
    @DefaultDispatcher private val computationDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val accountId = AccountIds.DEFAULT_ACCOUNT_ID

    val uiState: StateFlow<MeUiState> = combine(
        profileRepository.observeProfile(accountId),
        timetableRepository.observeAllCourses(),
        timetableRepository.observeCurrentSemester(),
        courseRecordRepository.observeAllRecords(),
    ) { profile, courses, currentSemester, records ->
        buildState(
            profile = profile,
            courses = courses,
            currentSemesterName = currentSemester?.name,
            records = records,
        )
    }.flowOn(computationDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MeUiState(),
    )

    fun updateGpaTarget(target: Double) {
        viewModelScope.launch {
            val current = profileRepository.getProfile(accountId) ?: defaultProfile()
            profileRepository.upsertProfile(
                current.copy(
                    // 目标 GPA 的上限跟学校制式走 —— 4.0 制不该能填 5.0
                    gpaTarget = target.coerceIn(0.0, current.gpaRule.scaleMax),
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    fun updateResumeText(text: String) {
        viewModelScope.launch {
            val current = profileRepository.getProfile(accountId) ?: defaultProfile()
            profileRepository.upsertProfile(
                current.copy(
                    resumeText = text,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /** 规则编辑页保存时调用。rule 已通过 init 校验。 */
    fun updateGpaRule(rule: GpaRule) {
        viewModelScope.launch {
            val current = profileRepository.getProfile(accountId) ?: defaultProfile()
            profileRepository.upsertProfile(
                current.copy(
                    gpaRule = rule,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    private fun defaultProfile() = StudentProfile(
        accountId = accountId,
        gpaTarget = 4.0,
        resumeText = "",
        gpaRule = GpaRule.DEFAULT,
        updatedAt = System.currentTimeMillis(),
    )

    private fun buildState(
        profile: StudentProfile?,
        courses: List<Course>,
        currentSemesterName: String?,
        records: List<CourseRecord>,
    ): MeUiState {
        val gpaTarget = profile?.gpaTarget ?: 4.0
        val resumeText = profile?.resumeText.orEmpty()
        val gpaRule = profile?.gpaRule ?: GpaRule.DEFAULT

        // ===== Phase 30：成绩记录接进 GPA =====
        //
        // 「courseId → 该课的全部记录」。有了它，[CalculateGpaUseCase] 才知道
        // 哪门课的成绩以「最新那条记录」为准、哪门课要回落到 courses 自己的绩点。
        val recordsByCourse: Map<Long, List<CourseRecord>> = records.groupBy { it.courseId }

        val gpaSummary = calculateGpa(
            courses = courses,
            excludedSemester = currentSemesterName,
            // 上限跟学校制式走 —— 5.0 制的 4.5 绩点不该被当成越界丢掉
            rule = gpaRule,
            recordsByCourse = recordsByCourse,
        )

        // ===== 加权统计（加权平均分 / 加权绩点）=====
        val weighted = weightedStatistics(
            courses = courses,
            excludedSemester = currentSemesterName,
            records = records,
            rule = gpaRule,
        )

        // ===== GF 反推（按伙伴给的公式） =====
        // S = 已修学分 = gpaSummary.totalCredits
        // G0 = 现有 GPA = gpaSummary.gpa
        // F = 未来还要修的学分：当前没有专门的"未来课程"概念 → 用「目标 - 已修」近似，
        //     或在没有 F 数据时（gpaSummary.totalCredits 已经覆盖到 gpaTarget 范围）→ 返回 NoFutureCredits
        // 这里采取保守做法：F = 0 → 报 NoFutureCredits（规则 3）
        // 未来若增加"未来课程清单"表，替换 F 即可
        val reverse = if (gpaSummary != null) {
            reverseCalculateGpa(
                earnedCredits = gpaSummary.totalCredits,
                currentGpa = gpaSummary.gpa,
                futureCredits = 0.0, // 暂无未来课程概念；F=0 走规则 3
                targetGpa = gpaTarget,
                rule = gpaRule,
            )
        } else {
            null
        }

        return MeUiState(
            gpaTarget = gpaTarget,
            gpaRule = gpaRule,
            gpaSummary = gpaSummary,
            weightedAverageScore = weighted.averageScore,
            weightedGradePoint = weighted.gradePoint,
            reverseResult = reverse,
            currentSemesterName = currentSemesterName,
            resumeText = resumeText,
        )
    }

    /**
     * 加权平均分 / 加权绩点
     *
     * ## 口径
     *
     * - **课程集合与 GPA 一致**：排除当前学期（在修的课还没出分）
     * - **每门课只取「现有成绩」**（`recordedAt` 最新那条）——
     *   否则一门课的期初 / 期中 / 期末会被**重复计权**（4 学分的课算了两遍）
     * - **学分 ≤ 0 的记录不参与**（与 `courses` 侧 GPA 口径一致）
     *
     * ## 为什么没有记录时是 `null` 而不是 0
     *
     * 「平均分 0 分」和「**没有录过成绩**」是两件完全不同的事。
     * 返回 0 会让界面显示「加权平均分 0.00」，用户以为自己是 0 分 —— 那是**误导**。
     * 所以这里返回 `null`，界面显示「暂无」。
     */
    private fun weightedStatistics(
        courses: List<Course>,
        excludedSemester: String?,
        records: List<CourseRecord>,
        rule: GpaRule,
    ): WeightedStatistics {
        // 与 GPA 同一批课：排除当前学期
        val eligibleCourseIds = courses
            .filter { excludedSemester == null || it.semester != excludedSemester }
            .map { it.id }
            .toSet()

        // 每门课取「现有成绩」（最新那条），再筛掉学分 ≤ 0 的
        val currentRecords = CourseRecordStatistics.currentRecordsByCourse(records)
            .values
            .filter { it.courseId in eligibleCourseIds }
        val eligible = CourseRecordStatistics.eligibleForWeighted(currentRecords)

        return WeightedStatistics(
            averageScore = CourseRecordStatistics.weightedAverageScore(eligible),
            gradePoint = CourseRecordStatistics.weightedGradePoint(eligible, rule),
        )
    }
}

/**
 * 加权统计结果
 *
 * @param averageScore 加权平均分（null = 没有可统计的成绩记录）
 * @param gradePoint 加权绩点（null = 没有可统计的成绩记录）
 */
data class WeightedStatistics(
    val averageScore: Double? = null,
    val gradePoint: Double? = null,
)

data class MeUiState(
    /** 目标 GPA（用户输入） */
    val gpaTarget: Double = 4.0,
    /** GPA 计算规则（学校定制） */
    val gpaRule: GpaRule = GpaRule.DEFAULT,
    /** GPA 计算结果（null = 没有有效成绩） */
    val gpaSummary: GpaSummary? = null,
    /**
     * 加权平均分（Phase 30）
     *
     * null = 没有录过成绩记录 —— 界面显示「暂无」，**不是 0**。
     */
    val weightedAverageScore: Double? = null,
    /**
     * 加权绩点（Phase 30）
     *
     * 与 [gpaSummary] 的普通 GPA 口径不同：这里是**按学分加权**的，
     * 而且只统计有成绩记录的课程。null = 没有可统计的数据。
     */
    val weightedGradePoint: Double? = null,
    /** GF 反推结果（null = 还没算，比如没有 GPA 数据） */
    val reverseResult: GpaReverseResult? = null,
    /** 当前学期（用于显示"已排除 X"） */
    val currentSemesterName: String? = null,
    /** 个人陈述 */
    val resumeText: String = "",
)
