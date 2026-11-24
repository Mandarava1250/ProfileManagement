package com.example.personalassistant.feature.calendar.data

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.calendar.data.repository.FakeCalendarRepository
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.usecase.GenerateCourseEventsUseCase
import com.example.personalassistant.feature.timetable.data.repository.FakeTimetableRepository
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.Semester
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 30 P6.4：端口 [com.example.personalassistant.feature.timetable.domain.CourseEventGenerator]
 * 的日历侧实现
 *
 * 端口本身很薄，但它藏着一个**很容易写错**的地方：学期名查不到时怎么办。
 * 悄悄回落去「当前学期」的话，用户点了 A 学期的生成按钮，
 * 看到的却是 B 学期的课出现在了日历上 —— 而且没有任何提示。
 * 所以这里把它钉死：**查不到就什么都不做**。
 *
 * ## 基准
 *
 * 学期开始日 = 2026-11-02（周一）→ 第 1 周 = 11/02(周一) ~ 11/08(周日)。
 */
class CalendarCourseEventGeneratorTest {

    private val semesterStart: LocalDate = LocalDate.of(2026, 11, 2)

    private val timetable = FakeTimetableRepository()
    private val calendar = FakeCalendarRepository()
    private val generator = CalendarCourseEventGenerator(
        timetableRepository = timetable,
        generateCourseEvents = GenerateCourseEventsUseCase(calendar),
    )

    @Test
    fun `正常路径 生成事件并翻译计数`() = runTest {
        val semester = seedSemester(name = "2026-2027-1", isCurrent = true)
        seedMondayCourse(semester.name)

        val result = generator.generate(semester.name, overwrite = false)

        assertEquals(1, result.created)
        assertEquals(0, result.skipped)
        assertEquals(0, result.overwritten)

        val event = calendarEvents().single()
        assertEquals("高等数学", event.title)
        assertEquals(1L, event.linkedCourseId)
    }

    @Test
    fun `学期名查不到 什么都不生成 也不回落到当前学期`() = runTest {
        // 当前学期是「2026-2027-2」，里面有课
        val current = seedSemester(name = "2026-2027-2", isCurrent = true)
        seedMondayCourse(current.name)

        // 但用户要的是另一个学期 —— 而那个学期不存在
        val result = generator.generate("根本不存在的学期", overwrite = false)

        assertEquals(0, result.created)
        assertEquals(0, result.skipped)
        assertEquals(0, result.overwritten)
        // ⚠️ 关键：当前学期的课**不能**被顺手生成
        assertTrue("不该生成任何事件", calendarEvents().isEmpty())
    }

    @Test
    fun `学期名为空 用当前学期`() = runTest {
        val current = seedSemester(name = "2026-2027-3", isCurrent = true)
        seedMondayCourse(current.name)

        val result = generator.generate(semester = null, overwrite = false)

        assertEquals(1, result.created)
        assertEquals(1, calendarEvents().size)
    }

    @Test
    fun `覆盖模式 旧事件被替换 计数翻译成 overwritten`() = runTest {
        val semester = seedSemester(name = "2026-2027-1", isCurrent = true)
        seedMondayCourse(semester.name)

        // 先增量生成一次
        generator.generate(semester.name, overwrite = false)
        assertEquals(1, calendarEvents().size)

        // 再覆盖生成一次
        val result = generator.generate(semester.name, overwrite = true)

        assertEquals(1, result.created)
        assertEquals(1, result.overwritten)
        // 还是那一个事件，不是两个
        assertEquals(1, calendarEvents().size)
    }

    // ==================== helpers ====================

    private suspend fun seedSemester(name: String, isCurrent: Boolean): Semester {
        val semester = Semester(
            name = name,
            startDate = SemesterDateResolver.toStartOfDayMillis(semesterStart),
            endDate = SemesterDateResolver.toStartOfDayMillis(LocalDate.of(2026, 11, 8)),
            isCurrent = isCurrent,
        )
        timetable.seedSemester(semester)
        return semester
    }

    /** 周一 8:00 一节课 */
    private suspend fun seedMondayCourse(semesterName: String) {
        timetable.seedCourse(
            Course(
                id = 1L,
                name = "高等数学",
                dayOfWeek = 1,
                startTime = 8 * 60,
                endTime = 8 * 60 + 45,
                color = 0xFF6750A4.toInt(),
                semester = semesterName,
            ),
        )
        timetable.seedSessions(
            1L,
            listOf(
                CourseSession(
                    id = 11L,
                    courseId = 1L,
                    dayOfWeek = 1,
                    startTime = 8 * 60,
                    endTime = 8 * 60 + 45,
                    sortOrder = 0,
                ),
            ),
        )
    }

    /** 取出 Fake 日历仓储里的全部事件 */
    private suspend fun calendarEvents(): List<Event> =
        calendar.observeEventsByMonthRange(0L, Long.MAX_VALUE).first()
}
