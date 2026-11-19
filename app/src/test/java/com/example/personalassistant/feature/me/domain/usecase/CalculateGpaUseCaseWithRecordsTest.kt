package com.example.personalassistant.feature.me.domain.usecase

import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GradeMapping
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Phase 30：GPA 计算与成绩记录的**向后兼容**守卫
 *
 * ## 这一组用例守的是什么
 *
 * 老用户装上新版之后，`course_records` 里**可能一条记录都没有**
 * （迁移只给「有 gradePoint 且有学分」的课搬记录；用户导入的老备份同样没有）。
 * 这时 GPA **必须**还能算出来 —— 回落 `courses.gradePoint` / `courses.credit`。
 *
 * 不回落的话，老用户的 GPA 直接变 0 —— 那是能把用户吓跑、也能把应用评价打崩的回归。
 */
class CalculateGpaUseCaseWithRecordsTest {

    private val useCase = CalculateGpaUseCase()

    // ===== 向后兼容 =====

    @Test
    fun `没有成绩记录的课仍能算出 GPA`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 3.5),
        )
        val summary = useCase(courses, excludedSemester = null)
        assertNotNull("老用户（无成绩记录）GPA 必须能算出来", summary)
        assertEquals(3.5, summary!!.gpa, 0.0001)
        assertEquals(4.0, summary.totalCredits, 0.0001)
        assertEquals(1, summary.courseCount)
    }

    @Test
    fun `传空的成绩记录 Map 与不传完全等价`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 3.5),
            course(id = 2L, name = "体育", credit = 1.0, gradePoint = 4.0),
        )
        val withoutRecords = useCase(courses, excludedSemester = null)
        val withEmptyRecords = useCase(courses, excludedSemester = null, recordsByCourse = emptyMap())
        assertEquals(withoutRecords?.gpa, withEmptyRecords?.gpa)
        assertEquals(withoutRecords?.totalCredits, withEmptyRecords?.totalCredits)
        assertEquals(withoutRecords?.courseCount, withEmptyRecords?.courseCount)
    }

    @Test
    fun `只有一部分课有记录时另一部分仍回落 courses`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 3.5),
            course(id = 2L, name = "体育", credit = 2.0, gradePoint = 4.0),
        )
        val records = mapOf(
            1L to listOf(record(courseId = 1L, score = 95.0, credit = 4.0, at = 2000L)),
        )
        // 课 1 用记录：95 分 → 4.0 绩点；课 2 回落 courses：4.0 绩点、2 学分
        // (4.0×4 + 4.0×2) / 6 = 24/6 = 4.0
        val summary = useCase(courses, excludedSemester = null, recordsByCourse = records)
        assertNotNull(summary)
        assertEquals(4.0, summary!!.gpa, 0.0001)
        assertEquals(6.0, summary.totalCredits, 0.0001)
        assertEquals(2, summary.courseCount)
    }

    // ===== 有记录时以记录为准 =====

    @Test
    fun `有成绩记录时优先用记录而不是 courses 的成绩`() {
        val courses = listOf(
            // courses 上写的是 3.5 绩点，记录里是 95 分（4.0 绩点）
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 3.5),
        )
        val records = mapOf(
            1L to listOf(record(courseId = 1L, score = 95.0, credit = 4.0, at = 2000L)),
        )
        val summary = useCase(courses, excludedSemester = null, recordsByCourse = records)
        assertNotNull(summary)
        assertEquals(4.0, summary!!.gpa, 0.0001)
    }

    @Test
    fun `有多条记录时取最新那条`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 3.5),
        )
        val records = mapOf(
            1L to listOf(
                record(id = 1L, courseId = 1L, score = 70.0, credit = 4.0, at = 1000L),
                record(id = 2L, courseId = 1L, score = 95.0, credit = 4.0, at = 3000L),
                record(id = 3L, courseId = 1L, score = 85.0, credit = 4.0, at = 2000L),
            ),
        )
        val summary = useCase(courses, excludedSemester = null, recordsByCourse = records)
        assertNotNull(summary)
        assertEquals(4.0, summary!!.gpa, 0.0001) // 95 分 → 4.0
        assertEquals(4.0, summary.totalCredits, 0.0001)
        assertEquals(1, summary.courseCount)
    }

    @Test
    fun `记录的学分用记录自己的快照而不是课程的学分`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 4.0),
        )
        val records = mapOf(
            // 这条记录当时的学分是 2.0（课程后来把学分改成了 4.0）
            1L to listOf(record(courseId = 1L, score = 90.0, credit = 2.0, at = 1000L)),
        )
        val summary = useCase(courses, excludedSemester = null, recordsByCourse = records)
        assertNotNull(summary)
        assertEquals(2.0, summary!!.totalCredits, 0.0001)
    }

    @Test
    fun `记录侧绩点按当前规则实时换算`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 4.0),
        )
        val records = mapOf(
            1L to listOf(record(courseId = 1L, score = 90.0, credit = 4.0, at = 1000L)),
        )
        val rule50 = GpaRule(
            scaleMax = 5.0,
            gradingScale = listOf(
                GradeMapping(90, 5.0),
                GradeMapping(80, 4.0),
                GradeMapping(70, 3.0),
                GradeMapping(60, 2.0),
            ),
        )
        // 4.0 制：90 分 → 4.0；5.0 制：90 分 → 5.0
        assertEquals(
            4.0,
            useCase(courses, null, recordsByCourse = records)!!.gpa,
            0.0001,
        )
        assertEquals(
            5.0,
            useCase(courses, null, rule = rule50, recordsByCourse = records)!!.gpa,
            0.0001,
        )
    }

    @Test
    fun `记录的学分不大于 0 时该课不参与计算`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 4.0),
        )
        val records = mapOf(
            1L to listOf(record(courseId = 1L, score = 90.0, credit = 0.0, at = 1000L)),
        )
        // 记录存在但学分 ≤ 0 → 该课不贡献数据 → 没有有效课程 → null
        assertNull(useCase(courses, excludedSemester = null, recordsByCourse = records))
    }

    @Test
    fun `当前学期的课仍被排除`() {
        val courses = listOf(
            course(id = 1L, name = "高等数学", credit = 4.0, gradePoint = 4.0, semester = "2025-2026-2"),
        )
        val records = mapOf(
            1L to listOf(record(courseId = 1L, score = 95.0, credit = 4.0, at = 1000L)),
        )
        // 有记录也不例外 —— 学期排除的口径没变
        assertNull(
            useCase(
                courses,
                excludedSemester = "2025-2026-2",
                recordsByCourse = records,
            ),
        )
    }

    // ===== helpers =====

    private fun course(
        id: Long,
        name: String,
        credit: Double?,
        gradePoint: Double?,
        semester: String? = "2025-2026-1",
    ): Course = Course(
        id = id,
        name = name,
        dayOfWeek = 1,
        startTime = 480,
        endTime = 525,
        color = 0,
        semester = semester,
        credit = credit,
        gradePoint = gradePoint,
    )

    private fun record(
        id: Long = 1L,
        courseId: Long,
        score: Double,
        credit: Double,
        at: Long,
    ): CourseRecord = CourseRecord(
        id = id,
        courseId = courseId,
        semester = "2025-2026-1",
        score = score,
        credit = credit,
        type = CourseRecordType.FINAL,
        recordedAt = at,
        note = null,
    )
}
