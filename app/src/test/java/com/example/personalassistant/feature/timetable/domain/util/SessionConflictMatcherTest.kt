package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 31 2.5：课次冲突的**唯一判定处**（[SessionConflictMatcher]）
 *
 * 这层被 Repository 与 UpsertCourseUseCase 共用 ——
 * 两边判定不一致是最难查的一类 bug（Repository 说撞了、UseCase 却找不到撞的课时）。
 *
 * 三条口径：
 * 1. 时间重叠
 * 2. 周次相交（「1-8 周」和「9-16 周」不算撞）
 * 3. 具体周次收窄（传了 weekNumber 时，双方都要在那一周真的上课）
 */
class SessionConflictMatcherTest {

    private fun course(
        id: Long = 10L,
        name: String = "高数",
        dayOfWeek: Int = 1,
        startTime: Int = 540,
        endTime: Int = 600,
        weeks: String? = null,
        sessions: List<CourseSession> = emptyList(),
    ) = Course(
        id = id,
        name = name,
        dayOfWeek = dayOfWeek,
        startTime = startTime,
        endTime = endTime,
        color = 0,
        weeks = weeks,
        sessions = sessions,
    )

    private fun session(
        courseId: Long = 0L,
        dayOfWeek: Int = 1,
        startTime: Int = 540,
        endTime: Int = 600,
        sortOrder: Int = 0,
        weeks: String? = null,
    ) = CourseSession(
        courseId = courseId,
        dayOfWeek = dayOfWeek,
        startTime = startTime,
        endTime = endTime,
        sortOrder = sortOrder,
        weeks = weeks,
    )

    @Test
    fun `时间不重叠 → 不算冲突`() {
        val mine = session(dayOfWeek = 1, startTime = 480, endTime = 540)
        val other = course(dayOfWeek = 2, startTime = 480, endTime = 540)

        assertNull(SessionConflictMatcher.findMatch(mine, null, other))
    }

    @Test
    fun `时间重叠 → 算冲突`() {
        val mine = session(dayOfWeek = 1, startTime = 555, endTime = 615)
        val other = course(dayOfWeek = 1, startTime = 540, endTime = 600)

        val match = SessionConflictMatcher.findMatch(mine, null, other)
        assertNotNull(match)
        assertEquals(540, match!!.theirSession.startTime)
    }

    @Test
    fun `周次完全不相交 → 不算冲突`() {
        val mine = session(dayOfWeek = 1, startTime = 540, endTime = 600)
        // 对方只上 9-16 周，我方只上 1-8 周 → 一次都不会同时上
        val other = course(dayOfWeek = 1, startTime = 540, endTime = 600, weeks = "9-16")

        assertNull(
            SessionConflictMatcher.findMatch(mine, "1-8", other),
        )
    }

    @Test
    fun `周次部分相交 → 算冲突 且带上公共周次`() {
        val mine = session(dayOfWeek = 1, startTime = 540, endTime = 600)
        val other = course(dayOfWeek = 1, startTime = 540, endTime = 600, weeks = "5-16")

        val match = SessionConflictMatcher.findMatch(mine, "1-8", other)
        assertNotNull(match)
        // 公共周次 = 我方 1-8 ∩ 对方 5-16 = 5-8
        assertEquals(listOf(5..8), match!!.weeks.segments)
        assertEquals("5-8 周", match.weeks.describe())
    }

    @Test
    fun `两边都是全学期 → 算冲突`() {
        val mine = session(dayOfWeek = 1, startTime = 540, endTime = 600)
        val other = course(dayOfWeek = 1, startTime = 540, endTime = 600)

        val match = SessionConflictMatcher.findMatch(mine, null, other)
        assertNotNull(match)
        assertTrue(match!!.weeks.wholeSemester)
    }

    @Test
    fun `课时自己的 weeks 优先于课程级`() {
        // 课程级 1-16（全学期），但**这个课时**只在 9-16 周上
        val mine = session(dayOfWeek = 1, startTime = 540, endTime = 600)
        val other = course(
            dayOfWeek = 1,
            startTime = 540,
            endTime = 600,
            weeks = "1-16",
            sessions = listOf(
                session(courseId = 10L, dayOfWeek = 1, startTime = 540, endTime = 600, weeks = "9-16"),
            ),
        )

        // 我方 1-8 周 vs 对方课时 9-16 周 → 不撞
        assertNull(SessionConflictMatcher.findMatch(mine, "1-8", other))
        // 我方 9-16 周 → 撞
        assertNotNull(SessionConflictMatcher.findMatch(mine, "9-16", other))
    }

    @Test
    fun `指定周次时 双方都要在那一周上课`() {
        val mine = session(dayOfWeek = 1, startTime = 540, endTime = 600)
        val other = course(dayOfWeek = 1, startTime = 540, endTime = 600, weeks = "5-16")

        // 第 4 周：对方不上课 → 不撞
        assertNull(SessionConflictMatcher.findMatch(mine, "1-8", other, weekNumber = 4))
        // 第 6 周：两边都上课 → 撞
        assertNotNull(SessionConflictMatcher.findMatch(mine, "1-8", other, weekNumber = 6))
    }

    @Test
    fun `没有课时记录的老课程用主时段镜像兜底参与比较`() {
        // sessions 为空 → effectiveSessions 用主时段镜像兜底出一个课时
        val mine = session(dayOfWeek = 3, startTime = 555, endTime = 615)
        val legacy = course(dayOfWeek = 3, startTime = 540, endTime = 600)

        val match = SessionConflictMatcher.findMatch(mine, null, legacy)
        assertNotNull("老课程也必须能检测到冲突", match)
        assertEquals(3, match!!.theirSession.dayOfWeek)
    }

    @Test
    fun `对方第一个课时不撞 第二个课时撞 → 取第二个`() {
        val mine = session(dayOfWeek = 3, startTime = 555, endTime = 615)
        val other = course(
            dayOfWeek = 1,
            startTime = 480,
            endTime = 540,
            sessions = listOf(
                session(courseId = 10L, dayOfWeek = 1, startTime = 480, endTime = 540, sortOrder = 0),
                session(courseId = 10L, dayOfWeek = 3, startTime = 540, endTime = 600, sortOrder = 1),
            ),
        )

        val match = SessionConflictMatcher.findMatch(mine, null, other)
        assertNotNull(match)
        assertEquals(3, match!!.theirSession.dayOfWeek)
    }
}
