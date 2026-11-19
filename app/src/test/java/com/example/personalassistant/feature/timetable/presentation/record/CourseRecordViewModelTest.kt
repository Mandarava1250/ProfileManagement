package com.example.personalassistant.feature.timetable.presentation.record

import com.example.personalassistant.R
import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.FakeGpaRuleProvider
import com.example.personalassistant.feature.timetable.data.repository.FakeCourseRecordRepository
import com.example.personalassistant.feature.timetable.data.repository.FakeTimetableRepository
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
 * 成绩记录页 ViewModel 测试（Phase 30）
 *
 * 覆盖：
 * - 新增 / 修改 / 删除记录 → 列表跟着变
 * - 分数非法（>100 / <0 / 空）→ **拒绝保存并给提示，不写库**
 * - 对比卡片：分数差 / 绩点差正确；只有一条记录时的状态；退步显示为负
 *
 * 不引入 mockk：仓储用现成的 Fake，其余手写 fake。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CourseRecordViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val recordRepository = FakeCourseRecordRepository()
    private val timetableRepository = FakeTimetableRepository()
    private val ruleProvider = FakeGpaRuleProvider()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ===== 测试脚手架 =====

    private fun course(id: Long = 1L, credit: Double? = 4.0) = Course(
        id = id,
        name = "高数",
        dayOfWeek = 1,
        startTime = 8 * 60,
        endTime = 9 * 60 + 45,
        color = 0xFF3F7DE0.toInt(),
        semester = "2024-2025-1",
        credit = credit,
    )

    private fun record(
        id: Long = 0L,
        courseId: Long = 1L,
        score: Double = 80.0,
        credit: Double = 4.0,
        type: CourseRecordType = CourseRecordType.FINAL,
        recordedAt: Long = 1_000L,
        note: String? = null,
    ) = CourseRecord(
        id = id,
        courseId = courseId,
        semester = "2024-2025-1",
        score = score,
        credit = credit,
        type = type,
        recordedAt = recordedAt,
        note = note,
    )

    private fun viewModel() = CourseRecordViewModel(
        recordRepository = recordRepository,
        timetableRepository = timetableRepository,
        gpaRuleProvider = ruleProvider,
    )

    /**
     * 备好课程 + 载入页面
     *
     * 挂在 [TestScope] 上是因为要用 `advanceUntilIdle()` ——
     * 它是 TestScope 的扩展，不在测试作用域里就没有接收者。
     */
    private suspend fun TestScope.prepared(): CourseRecordViewModel {
        timetableRepository.seedCourse(course())
        val vm = viewModel()
        vm.initialize(1L)
        advanceUntilIdle()
        return vm
    }

    // ===== 增 / 改 / 删 =====

    @Test
    fun `新增记录后列表出现该记录`() = runTest {
        val vm = prepared()

        vm.openCreate()
        vm.updateScoreText("88")
        vm.updateCreditText("4")
        vm.updateType(CourseRecordType.FINAL)
        vm.save()
        advanceUntilIdle()

        val records = vm.uiState.value.records
        assertEquals(1, records.size)
        assertEquals(88.0, records[0].score, 0.001)
        assertEquals(4.0, records[0].credit, 0.001)
        assertEquals(CourseRecordType.FINAL, records[0].type)
        // 编辑器保存后关闭
        assertNull(vm.uiState.value.editor)
    }

    @Test
    fun `修改记录后列表更新为新值`() = runTest {
        recordRepository.seed(record(id = 1L, score = 70.0))
        val vm = prepared()
        assertEquals(1, vm.uiState.value.records.size)

        val target = vm.uiState.value.records.first()
        vm.openEdit(target)
        assertEquals("70", vm.uiState.value.editor?.scoreText)
        vm.updateScoreText("95")
        vm.save()
        advanceUntilIdle()

        val records = vm.uiState.value.records
        assertEquals(1, records.size)
        assertEquals(95.0, records.first().score, 0.001)
    }

    @Test
    fun `删除记录后列表移除该记录`() = runTest {
        recordRepository.seed(record(id = 1L))
        recordRepository.seed(record(id = 2L, score = 90.0, recordedAt = 2_000L))
        val vm = prepared()
        assertEquals(2, vm.uiState.value.records.size)

        val target = vm.uiState.value.records.first()
        vm.requestDelete(target)
        // 先确认，删除才真的发生
        assertNotNull(vm.uiState.value.pendingDelete)
        vm.confirmDelete()
        advanceUntilIdle()

        val records = vm.uiState.value.records
        assertEquals(1, records.size)
        assertTrue(records.none { it.id == target.id })
    }

    @Test
    fun `记录按记录时间倒序排列`() = runTest {
        recordRepository.seed(record(id = 1L, recordedAt = 1_000L, score = 60.0))
        recordRepository.seed(record(id = 2L, recordedAt = 3_000L, score = 80.0))
        recordRepository.seed(record(id = 3L, recordedAt = 2_000L, score = 70.0))
        val vm = prepared()

        val scores = vm.uiState.value.records.map { it.score }
        assertEquals(listOf(80.0, 70.0, 60.0), scores)
    }

    // ===== 分数校验：非法就不写库 =====

    @Test
    fun `分数为空时拒绝保存并给出提示`() = runTest {
        val vm = prepared()

        vm.openCreate()
        vm.updateScoreText("")
        vm.updateCreditText("4")
        vm.save()
        advanceUntilIdle()

        assertEquals(0, recordRepository.upsertCount)
        assertEquals(R.string.course_record_error_score_empty, vm.uiState.value.editor?.scoreError)
        // 编辑器还开着，用户改完就能再存
        assertNotNull(vm.uiState.value.editor)
        assertTrue(vm.uiState.value.records.isEmpty())
    }

    @Test
    fun `分数超过 100 时拒绝保存并给出提示`() = runTest {
        val vm = prepared()

        vm.openCreate()
        vm.updateScoreText("101")
        vm.updateCreditText("4")
        vm.save()
        advanceUntilIdle()

        assertEquals(0, recordRepository.upsertCount)
        assertEquals(R.string.course_record_error_score_range, vm.uiState.value.editor?.scoreError)
        assertTrue(vm.uiState.value.records.isEmpty())
    }

    @Test
    fun `分数小于 0 时拒绝保存并给出提示`() = runTest {
        val vm = prepared()

        vm.openCreate()
        vm.updateScoreText("-1")
        vm.updateCreditText("4")
        vm.save()
        advanceUntilIdle()

        assertEquals(0, recordRepository.upsertCount)
        assertEquals(R.string.course_record_error_score_range, vm.uiState.value.editor?.scoreError)
        assertTrue(vm.uiState.value.records.isEmpty())
    }

    @Test
    fun `分数不是数字时拒绝保存并给出提示`() = runTest {
        val vm = prepared()

        vm.openCreate()
        vm.updateScoreText("abc")
        vm.updateCreditText("4")
        vm.save()
        advanceUntilIdle()

        assertEquals(0, recordRepository.upsertCount)
        assertEquals(R.string.course_record_error_score_not_number, vm.uiState.value.editor?.scoreError)
    }

    @Test
    fun `学分为空时拒绝保存并给出提示`() = runTest {
        val vm = prepared()

        vm.openCreate()
        vm.updateScoreText("88")
        vm.updateCreditText("")
        vm.save()
        advanceUntilIdle()

        assertEquals(0, recordRepository.upsertCount)
        assertEquals(R.string.course_record_error_credit_empty, vm.uiState.value.editor?.creditError)
    }

    // ===== 对比卡片 =====

    @Test
    fun `没有记录时对比状态为无记录`() = runTest {
        val vm = prepared()
        assertEquals(CourseRecordComparisonState.NoRecord, vm.uiState.value.comparison)
    }

    @Test
    fun `只有一条记录时对比状态为不可比而不是差值为零`() = runTest {
        recordRepository.seed(record(id = 1L, score = 88.0))
        val vm = prepared()

        assertEquals(CourseRecordComparisonState.SingleRecord, vm.uiState.value.comparison)
    }

    @Test
    fun `初学与现有的分数差与绩点差正确`() = runTest {
        // 4.0 制：60 分 → 1.0 绩点，85 分 → 3.0 绩点
        recordRepository.seed(
            record(id = 1L, score = 60.0, type = CourseRecordType.INITIAL, recordedAt = 1_000L),
        )
        recordRepository.seed(
            record(id = 2L, score = 85.0, type = CourseRecordType.FINAL, recordedAt = 2_000L),
        )
        val vm = prepared()

        val comparison = (vm.uiState.value.comparison as CourseRecordComparisonState.Comparable).comparison
        assertEquals(25.0, comparison.scoreDiff, 0.001)
        assertEquals(2.0, comparison.gradePointDiff, 0.001)
        assertEquals(60.0, comparison.initial.score, 0.001)
        assertEquals(85.0, comparison.current.score, 0.001)
    }

    @Test
    fun `退步时分数差与绩点差为负且文案如实显示负号`() = runTest {
        // 4.0 制：90 分 → 4.0 绩点，70 分 → 2.0 绩点
        recordRepository.seed(
            record(id = 1L, score = 90.0, type = CourseRecordType.INITIAL, recordedAt = 1_000L),
        )
        recordRepository.seed(
            record(id = 2L, score = 70.0, type = CourseRecordType.FINAL, recordedAt = 2_000L),
        )
        val vm = prepared()

        val comparison = (vm.uiState.value.comparison as CourseRecordComparisonState.Comparable).comparison
        assertEquals(-20.0, comparison.scoreDiff, 0.001)
        assertEquals(-2.0, comparison.gradePointDiff, 0.001)
        // 文案层：负数就显示负号，不粉饰成「进步」
        assertEquals("-20.0", formatSignedDiff(comparison.scoreDiff))
        assertEquals("-2.0", formatSignedDiff(comparison.gradePointDiff))
    }

    @Test
    fun `进步时差值文案带正号`() = runTest {
        assertEquals("+5.0", formatSignedDiff(5.0))
        assertEquals("0.0", formatSignedDiff(0.0))
    }
}
