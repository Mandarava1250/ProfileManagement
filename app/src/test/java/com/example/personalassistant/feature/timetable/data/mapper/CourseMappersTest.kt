package com.example.personalassistant.feature.timetable.data.mapper

import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.domain.model.resolvedLocation
import com.example.personalassistant.feature.timetable.domain.model.resolvedTeacher
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import org.junit.Assert.assertEquals
import org.junit.Test

class CourseMappersTest {

    @Test
    fun `课时的周数地点和教师覆盖在映射后保持独立`() {
        val course = courseEntity().toDomainWithSessions(
            listOf(
                session(sortOrder = 0, teacher = "新老师", location = "一教 101", weeks = "1-8"),
                session(sortOrder = 1, teacher = "王老师", location = "二教 202", weeks = "9-16"),
            ),
        )

        assertEquals("课程老师", course.teacher)
        assertEquals(2, course.sessions.size)
        assertEquals("新老师", course.sessions[0].teacher)
        assertEquals("一教 101", course.sessions[0].location)
        assertEquals("1-8", course.sessions[0].weeks)
        assertEquals("王老师", course.sessions[1].teacher)
        assertEquals("9-16", course.sessions[1].weeks)
    }

    @Test
    fun `空课时元信息保留回落语义`() {
        val course = courseEntity().toDomainWithSessions(
            listOf(
                session(sortOrder = 0),
                session(sortOrder = 1),
            ),
        )

        assertEquals("课程老师", course.teacher)
        assertEquals("教三 201", course.location)
        assertEquals(2, course.sessions.size)
        assertEquals("课程老师", course.sessions[0].resolvedTeacher(course.teacher))
        assertEquals("教三 201", course.sessions[0].resolvedLocation(course.location))
        assertEquals("1-16", course.sessions[0].resolvedWeeks(course.weeks))
    }

    private fun courseEntity() = CourseEntity(
        id = 1L,
        name = "高数",
        teacher = "课程老师",
        location = "教三 201",
        dayOfWeek = 1,
        startTime = 8 * 60,
        endTime = 9 * 60 + 45,
        color = 0xFFE57373.toInt(),
        weeks = "1-16",
    )

    private fun session(
        sortOrder: Int,
        teacher: String = "",
        location: String = "",
        weeks: String? = null,
    ) = CourseSessionEntity(
        id = (sortOrder + 1).toLong(),
        courseId = 1L,
        sortOrder = sortOrder,
        dayOfWeek = sortOrder + 1,
        startTime = 8 * 60,
        endTime = 8 * 60 + 45,
        teacher = teacher,
        location = location,
        weeks = weeks,
    )
}
