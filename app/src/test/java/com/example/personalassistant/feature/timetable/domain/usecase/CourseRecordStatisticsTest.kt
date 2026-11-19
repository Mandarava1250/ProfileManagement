package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GradeMapping
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 30：成绩记录统计计算的纯函数断言
 *
 * 全部是**手算可验证**的用例 —— 不用 Room、不用协程、不用 Hilt。
 */
class CourseRecordStatisticsTest {

    // ===== 加权平均分 =====

    @Test
    fun `加权平均分按学分加权`() {
        // (90×4 + 80×2) / (4+2) = 520 / 6 = 86.666...
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 80.0, credit = 2.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        val result = CourseRecordStatistics.weightedAverageScore(records)
        assertNotNull(result)
        assertEquals(520.0 / 6.0, result!!, 0.0001)
    }

    @Test
    fun `学分总和为 0 时加权平均分返回 null`() {
        // 「平均分 0 分」与「没有数据」是两件事 —— 不能混
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 0.0, type = CourseRecordType.INITIAL, at = 1000L),
        )
        assertNull(CourseRecordStatistics.weightedAverageScore(records))
    }

    @Test
    fun `空列表的加权平均分返回 null`() {
        assertNull(CourseRecordStatistics.weightedAverageScore(emptyList()))
    }

    @Test
    fun `加权平均分不做过滤——给多少条算多少条`() {
        // 学分 0 的记录权重为 0，不影响结果；公式就是字面意思
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 50.0, credit = 0.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        assertEquals(90.0, CourseRecordStatistics.weightedAverageScore(records)!!, 0.0001)
    }

    @Test
    fun `eligibleForWeighted 挑出学分大于 0 的记录`() {
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 50.0, credit = 0.0, type = CourseRecordType.FINAL, at = 2000L),
            record(id = 3L, score = 60.0, credit = -1.0, type = CourseRecordType.FINAL, at = 3000L),
        )
        assertEquals(listOf(1L), CourseRecordStatistics.eligibleForWeighted(records).map { it.id })
    }

    // ===== 加权绩点 =====

    @Test
    fun `加权绩点按学分加权且绩点实时换算`() {
        // 4.0 制：90 → 4.0，80 → 3.0
        // (4.0×4 + 3.0×2) / 6 = 22/6 = 3.666...
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 80.0, credit = 2.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        val result = CourseRecordStatistics.weightedGradePoint(records)
        assertNotNull(result)
        assertEquals(22.0 / 6.0, result!!, 0.0001)
    }

    @Test
    fun `加权绩点学分总和为 0 时返回 null`() {
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 0.0, type = CourseRecordType.INITIAL, at = 1000L),
        )
        assertNull(CourseRecordStatistics.weightedGradePoint(records))
    }

    @Test
    fun `空列表的加权绩点返回 null`() {
        assertNull(CourseRecordStatistics.weightedGradePoint(emptyList()))
    }

    @Test
    fun `同一份成绩在不同制式下算出不同的加权绩点`() {
        // 这一条是「绩点没有被快照固化」的**决定性证据**：
        // 库里只有 score，绩点每次都按**当前**规则现算。
        val records = listOf(
            record(id = 1L, score = 90.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 80.0, credit = 2.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        val rule40 = GpaRule.DEFAULT
        val rule50 = GpaRule(
            scaleMax = 5.0,
            gradingScale = listOf(
                GradeMapping(90, 5.0),
                GradeMapping(80, 4.0),
                GradeMapping(70, 3.0),
                GradeMapping(60, 2.0),
            ),
        )

        val under40 = CourseRecordStatistics.weightedGradePoint(records, rule40)!!
        val under50 = CourseRecordStatistics.weightedGradePoint(records, rule50)!!

        assertEquals(22.0 / 6.0, under40, 0.0001)
        // 5.0 制：90 → 5.0，80 → 4.0 → (5×4 + 4×2)/6 = 28/6
        assertEquals(28.0 / 6.0, under50, 0.0001)
        assertTrue("不同制式下结果必须不同", under40 != under50)
    }

    @Test
    fun `加权绩点用的是分数本身而不是四舍五入`() {
        // 89.5 落在「80 段」→ 3.0（四舍五入成 90 会变成 4.0，差整整 1.0 绩点）
        val records = listOf(
            record(id = 1L, score = 89.5, credit = 1.0, type = CourseRecordType.FINAL, at = 1000L),
        )
        assertEquals(3.0, CourseRecordStatistics.weightedGradePoint(records)!!, 0.0001)
    }

    // ===== 初学 vs 现有 =====

    @Test
    fun `有 INITIAL 记录时初学取它`() {
        val records = listOf(
            record(id = 1L, score = 70.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 95.0, credit = 4.0, type = CourseRecordType.FINAL, at = 3000L),
        )
        assertEquals(1L, CourseRecordStatistics.initialRecord(records)?.id)
    }

    @Test
    fun `多条 INITIAL 记录取 recordedAt 最早的那条`() {
        val records = listOf(
            record(id = 1L, score = 70.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 2000L),
            record(id = 2L, score = 60.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 3L, score = 95.0, credit = 4.0, type = CourseRecordType.FINAL, at = 3000L),
        )
        assertEquals(2L, CourseRecordStatistics.initialRecord(records)?.id)
    }

    @Test
    fun `没有 INITIAL 记录时初学退回最早的那条`() {
        val records = listOf(
            record(id = 1L, score = 80.0, credit = 4.0, type = CourseRecordType.MIDTERM, at = 2000L),
            record(id = 2L, score = 70.0, credit = 4.0, type = CourseRecordType.FINAL, at = 1000L),
        )
        assertEquals(2L, CourseRecordStatistics.initialRecord(records)?.id)
    }

    @Test
    fun `现有成绩取 recordedAt 最新的一条`() {
        val records = listOf(
            record(id = 1L, score = 70.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 95.0, credit = 4.0, type = CourseRecordType.FINAL, at = 3000L),
            record(id = 3L, score = 88.0, credit = 4.0, type = CourseRecordType.MIDTERM, at = 2000L),
        )
        assertEquals(2L, CourseRecordStatistics.currentRecord(records)?.id)
    }

    @Test
    fun `没有记录时初学与现有都是 null`() {
        assertNull(CourseRecordStatistics.initialRecord(emptyList()))
        assertNull(CourseRecordStatistics.currentRecord(emptyList()))
        assertNull(CourseRecordStatistics.compareInitialAndCurrent(emptyList()))
    }

    @Test
    fun `初学与现有对比给出分数差与绩点差`() {
        val records = listOf(
            record(id = 1L, score = 70.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 90.0, credit = 4.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        val comparison = CourseRecordStatistics.compareInitialAndCurrent(records)
        assertNotNull(comparison)
        assertEquals(1L, comparison!!.initial.id)
        assertEquals(2L, comparison.current.id)
        // 分数差 = 90 - 70 = 20
        assertEquals(20.0, comparison.scoreDiff, 0.0001)
        // 绩点差 = 4.0（90 分） - 2.0（70 分） = 2.0
        assertEquals(2.0, comparison.initialGradePoint, 0.0001)
        assertEquals(4.0, comparison.currentGradePoint, 0.0001)
        assertEquals(2.0, comparison.gradePointDiff, 0.0001)
    }

    @Test
    fun `只有一条记录时进退步都是 0`() {
        val records = listOf(
            record(id = 1L, score = 85.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
        )
        val comparison = CourseRecordStatistics.compareInitialAndCurrent(records)!!
        assertEquals(1L, comparison.initial.id)
        assertEquals(1L, comparison.current.id)
        assertEquals(0.0, comparison.scoreDiff, 0.0001)
        assertEquals(0.0, comparison.gradePointDiff, 0.0001)
    }

    @Test
    fun `退步时差值是负数`() {
        val records = listOf(
            record(id = 1L, score = 95.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, score = 70.0, credit = 4.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        val comparison = CourseRecordStatistics.compareInitialAndCurrent(records)!!
        assertEquals(-25.0, comparison.scoreDiff, 0.0001)
        assertEquals(-2.0, comparison.gradePointDiff, 0.0001)
    }

    @Test
    fun `没有 INITIAL 记录时对比仍能给出结果`() {
        val records = listOf(
            record(id = 1L, score = 80.0, credit = 4.0, type = CourseRecordType.FINAL, at = 1000L),
            record(id = 2L, score = 90.0, credit = 4.0, type = CourseRecordType.MAKEUP, at = 2000L),
        )
        val comparison = CourseRecordStatistics.compareInitialAndCurrent(records)!!
        assertEquals(1L, comparison.initial.id)
        assertEquals(2L, comparison.current.id)
        assertEquals(10.0, comparison.scoreDiff, 0.0001)
    }

    @Test
    fun `类型未知的记录不会被当成初学`() {
        // 库里存了认不出来的类型字符串 → 领域层是 null → 不进「初学」候选
        val records = listOf(
            record(id = 1L, score = 70.0, credit = 4.0, type = null, at = 1000L),
            record(id = 2L, score = 90.0, credit = 4.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        // 没有 INITIAL → 退回最早那条（也就是那条未知类型的）
        assertEquals(1L, CourseRecordStatistics.initialRecord(records)?.id)
    }

    // ===== 每门课取现有成绩 =====

    @Test
    fun `currentRecordsByCourse 每门课各取最新一条`() {
        val records = listOf(
            record(id = 1L, courseId = 10L, score = 70.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, courseId = 10L, score = 92.0, credit = 4.0, type = CourseRecordType.FINAL, at = 3000L),
            record(id = 3L, courseId = 10L, score = 85.0, credit = 4.0, type = CourseRecordType.MIDTERM, at = 2000L),
            record(id = 4L, courseId = 20L, score = 60.0, credit = 2.0, type = CourseRecordType.FINAL, at = 1500L),
        )
        val byCourse = CourseRecordStatistics.currentRecordsByCourse(records)
        assertEquals(2, byCourse.size)
        assertEquals(2L, byCourse.getValue(10L).id)   // 课 10 取最新（92 分）
        assertEquals(4L, byCourse.getValue(20L).id)
    }

    @Test
    fun `每门课取一条后再算加权平均分才是平均值`() {
        // 全都丢进加权平均里 = 同一门课被重复计权（4 学分的课算了两遍）
        val records = listOf(
            record(id = 1L, courseId = 10L, score = 70.0, credit = 4.0, type = CourseRecordType.INITIAL, at = 1000L),
            record(id = 2L, courseId = 10L, score = 90.0, credit = 4.0, type = CourseRecordType.FINAL, at = 2000L),
            record(id = 3L, courseId = 20L, score = 80.0, credit = 2.0, type = CourseRecordType.FINAL, at = 2000L),
        )
        val perCourse = CourseRecordStatistics.currentRecordsByCourse(records).values.toList()
        // (90×4 + 80×2) / 6 = 520/6
        assertEquals(520.0 / 6.0, CourseRecordStatistics.weightedAverageScore(perCourse)!!, 0.0001)
    }

    // ===== helpers =====

    private fun record(
        id: Long,
        score: Double,
        credit: Double,
        type: CourseRecordType?,
        at: Long,
        courseId: Long = 1L,
    ): CourseRecord = CourseRecord(
        id = id,
        courseId = courseId,
        semester = "2025-2026-1",
        score = score,
        credit = credit,
        type = type,
        recordedAt = at,
        note = null,
    )
}
