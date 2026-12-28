package com.example.personalassistant.feature.me.presentation

import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.me.data.repository.FakeStudentProfileRepository
import com.example.personalassistant.feature.me.domain.model.StudentProfile
import com.example.personalassistant.feature.me.domain.usecase.CalculateGpaUseCase
import com.example.personalassistant.feature.me.domain.usecase.GpaSummary
import com.example.personalassistant.feature.me.domain.usecase.ReverseCalculateGpaUseCase
import com.example.personalassistant.feature.profile.data.local.AccountIds
import com.example.personalassistant.feature.timetable.data.repository.FakeCourseRecordRepository
import com.example.personalassistant.feature.timetable.data.repository.FakeTimetableRepository
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.model.Semester
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 「我」页 ViewModel 测试（Phase 30）
 *
 * 覆盖：
 * - 有成绩记录时，加权平均分 / 加权绩点正确
 * - **没有记录时回落既有 GPA**，加权值是 `null`（「暂无」，不是 0）
 * - **接线**：`recordsByCourse` 真的传进了 [CalculateGpaUseCase]
 *
 * 不引入 mockk：仓储用现成的 Fake，GPA 用例用子类记录入参。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val profileRepository = FakeStudentProfileRepository()
    private val timetableRepository = FakeTimetableRepository()
    private val recordRepository = FakeCourseRecordRepository()
    private val gpaUseCase = RecordingCalculateGpaUseCase()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ===== 测试脚手架 =====

    /** 记录调用入参的 GPA 用例（子类，非 mock） */
    private class RecordingCalculateGpaUseCase : CalculateGpaUseCase() {
        var callCount: Int = 0
            private set
        var lastRecordsByCourse: Map<Long, List<CourseRecord>>? = null
            private set
        var lastExcludedSemester: String? = null
            private set

        override fun invoke(
            courses: List<Course>,
            excludedSemester: String?,
            rule: GpaRule,
            recordsByCourse: Map<Long, List<CourseRecord>>,
        ): GpaSummary? {
            callCount++
            lastExcludedSemester = excludedSemester
            lastRecordsByCourse = recordsByCourse
            return super.invoke(courses, excludedSemester, rule, recordsByCourse)
        }
    }

    private val currentSemester = Semester(
        name = "2025-2026-1",
        startDate = 0L,
        endDate = 100L,
        isCurrent = true,
    )

    private fun course(
        id: Long,
        credit: Double? = null,
        gradePoint: Double? = null,
        semester: String = "2024-2025-1",
    ) = Course(
        id = id,
        name = "课程$id",
        dayOfWeek = 1,
        startTime = 8 * 60,
        endTime = 9 * 60 + 45,
        color = 0xFF3F7DE0.toInt(),
        semester = semester,
        credit = credit,
        gradePoint = gradePoint,
    )

    private fun record(
        id: Long = 0L,
        courseId: Long,
        score: Double,
        credit: Double,
        recordedAt: Long,
    ) = CourseRecord(
        id = id,
        courseId = courseId,
        semester = "2024-2025-1",
        score = score,
        credit = credit,
        type = null,
        recordedAt = recordedAt,
    )

    private fun viewModel() = MeViewModel(
        profileRepository = profileRepository,
        timetableRepository = timetableRepository,
        calculateGpa = gpaUseCase,
        reverseCalculateGpa = ReverseCalculateGpaUseCase(),
        courseRecordRepository = recordRepository,
        computationDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
    )

    /** 备好档案 + 学期 + 课，然后开始收集状态 */
    private suspend fun prepared(vm: MeViewModel): MeViewModel {
        profileRepository.seed(
            StudentProfile(
                accountId = AccountIds.DEFAULT_ACCOUNT_ID,
                gpaTarget = 4.0,
                resumeText = "",
                gpaRule = GpaRule.DEFAULT,
                updatedAt = 0L,
            ),
        )
        timetableRepository.seedSemester(currentSemester)
        return vm
    }

    // ===== 加权统计 =====

    @Test
    fun `有成绩记录时加权平均分与加权绩点正确`() = runTest {
        // 两门课：4 学分 90 分（绩点 4.0）、2 学分 70 分（绩点 2.0）
        timetableRepository.seedCourse(course(id = 1L))
        timetableRepository.seedCourse(course(id = 2L))
        recordRepository.seed(record(id = 1L, courseId = 1L, score = 90.0, credit = 4.0, recordedAt = 1_000L))
        recordRepository.seed(record(id = 2L, courseId = 2L, score = 70.0, credit = 2.0, recordedAt = 2_000L))

        val vm = prepared(viewModel())
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val state = vm.uiState.value
        // 加权平均分 = (90×4 + 70×2) / (4+2) = 500/6
        assertEquals(500.0 / 6.0, state.weightedAverageScore!!, 0.001)
        // 加权绩点 = (4.0×4 + 2.0×2) / (4+2) = 20/6
        assertEquals(20.0 / 6.0, state.weighteredGradePointOrFail(), 0.001)
        job.cancel()
    }

    @Test
    fun `没有成绩记录时加权值为空且GPA回落既有课程成绩`() = runTest {
        // 课程自带绩点 3.0、学分 4.0 —— 没有成绩记录时 GPA 要回落到这里
        timetableRepository.seedCourse(course(id = 1L, credit = 4.0, gradePoint = 3.0))

        val vm = prepared(viewModel())
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val state = vm.uiState.value
        // 回落：GPA 仍然是 3.0
        assertEquals(3.0, state.gpaSummary!!.gpa, 0.001)
        // 但加权值是「暂无」—— 不是 0
        assertNull(state.weightedAverageScore)
        assertNull(state.weightedGradePoint)
        job.cancel()
    }

    @Test
    fun `当前学期的课程不参与加权统计`() = runTest {
        timetableRepository.seedCourse(course(id = 1L, semester = "2025-2026-1"))
        recordRepository.seed(record(id = 1L, courseId = 1L, score = 90.0, credit = 4.0, recordedAt = 1_000L))

        val vm = prepared(viewModel())
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        // 在修的课还没出分 → 不该进加权统计
        assertNull(vm.uiState.value.weightedAverageScore)
        job.cancel()
    }

    // ===== 接线 =====

    @Test
    fun `成绩记录真的传进了GPA用例`() = runTest {
        timetableRepository.seedCourse(course(id = 1L))
        recordRepository.seed(record(id = 1L, courseId = 1L, score = 90.0, credit = 4.0, recordedAt = 1_000L))
        recordRepository.seed(record(id = 2L, courseId = 1L, score = 70.0, credit = 4.0, recordedAt = 2_000L))

        val vm = prepared(viewModel())
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        assertTrue(gpaUseCase.callCount > 0)
        val passed = gpaUseCase.lastRecordsByCourse
        assertNotNull(passed)
        // 按 courseId 分组，两条记录都在同一门课下
        assertEquals(setOf(1L), passed!!.keys)
        assertEquals(2, passed[1L]!!.size)
        // 当前学期被排除
        assertEquals("2025-2026-1", gpaUseCase.lastExcludedSemester)
        job.cancel()
    }

    @Test
    fun `没有成绩记录时GPA用例收到空映射`() = runTest {
        timetableRepository.seedCourse(course(id = 1L, credit = 4.0, gradePoint = 3.0))

        val vm = prepared(viewModel())
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        assertNotNull(gpaUseCase.lastRecordsByCourse)
        assertTrue(gpaUseCase.lastRecordsByCourse!!.isEmpty())
        job.cancel()
    }
}

/** 取加权绩点，null 时让断言失败而不是 NPE */
private fun MeUiState.weighteredGradePointOrFail(): Double =
    weightedGradePoint ?: throw AssertionError("加权绩点不应为 null")
