package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.calendar.data.repository.FakeCalendarRepository
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.model.Semester
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 30 P6.4：「课程 → 日历事件」一键生成
 *
 * 这层测的是**四条硬口径**（每一条错了都是「用户看到的东西跟课表对不上」）：
 *
 * 1. **断档周次**：周次规则 `"1-8,10-16"` → 第 9 周不产出事件
 * 2. **幂等**：同一门课同一天两节课（8:00 / 10:00）→ 生成**两个**事件，键不撞；
 *    再点一次「生成」→ 一个都不新增
 * 3. **停课**：那天不上 → **不产出**事件
 * 4. **改期**：事件落在**新日期**，但幂等键记的是**原定时刻**
 *
 * ## 基准
 *
 * 学期开始日 = 2026-11-02（周一）→ 第 1 周 = 11/02(周一) ~ 11/08(周日)。
 */
class GenerateCourseEventsUseCaseTest {

    private val semesterStart: LocalDate = LocalDate.of(2026, 11, 2)
    private val monday: LocalDate = LocalDate.of(2026, 11, 2)
    private val wednesday: LocalDate = LocalDate.of(2026, 11, 4)
    private val friday: LocalDate = LocalDate.of(2026, 11, 6)

    /** 整学期：2026-11-02 ~ 2027-02-21 = 正好 16 周 */
    private val fullSemester = semester(
        start = semesterStart,
        end = LocalDate.of(2027, 2, 21),
    )

    /** 第 1 周：2026-11-02 ~ 2026-11-08 */
    private val oneWeekSemester = semester(
        start = semesterStart,
        end = LocalDate.of(2026, 11, 8),
    )

    private val repository = FakeCalendarRepository()
    private val useCase = GenerateCourseEventsUseCase(repository)

    // ==================== 1. 断档周次 ====================

    @Test
    fun `断档周次 第9周不产出事件`() = runTest {
        val course = Course(
            id = 1L,
            name = "高等数学",
            dayOfWeek = 1,
            startTime = 8 * 60,
            endTime = 8 * 60 + 45,
            color = 0xFF6750A4.toInt(),
            semester = fullSemester.name,
            weeks = "1-8,10-16",
            sessions = listOf(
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

        val result = useCase(listOf(course), fullSemester)

        // 1-8 周（8 次）+ 10-16 周（7 次）= 15 次；第 9 周被规则排除
        assertEquals(15, result.created)
        assertEquals(15, repository.all().size)

        // 第 9 周的周一 = 11/02 + 8 周 = 12/28 —— 那天不能有事件
        val week9Monday = LocalDate.of(2026, 12, 28)
        assertTrue(
            "第 9 周不该产出事件",
            repository.all().none { SemesterDateResolver.toLocalDate(it.date) == week9Monday },
        )
    }

    // ==================== 2. 幂等 ====================

    @Test
    fun `同一门课同一天两节课 生成两个事件 键不撞`() = runTest {
        val course = twoSessionsSameDayCourse()

        val result = useCase(listOf(course), oneWeekSemester)

        assertEquals(2, result.created)
        val events = repository.all()
        assertEquals(2, events.size)

        // 两个事件的幂等键必须不同 —— 否则第二次生成时其中一节会被当成「已存在」跳过
        val keys = events.map { it.linkedCourseId to it.linkedCourseDate }.toSet()
        assertEquals(2, keys.size)

        // 键 = 原定日期 00:00 + 各自的开始分钟数（8:00 / 10:00）
        val dayStart = SemesterDateResolver.toStartOfDayMillis(monday)
        assertTrue(keys.contains(1L to (dayStart + 8 * 60 * 60_000L)))
        assertTrue(keys.contains(1L to (dayStart + 10 * 60 * 60_000L)))
    }

    @Test
    fun `再生成一次 已存在的键被跳过`() = runTest {
        val course = twoSessionsSameDayCourse()

        val first = useCase(listOf(course), oneWeekSemester)
        val second = useCase(listOf(course), oneWeekSemester)

        assertEquals(2, first.created)
        assertEquals(0, second.created)
        assertEquals(2, second.skipped)
        // 库里还是那 2 个，不多不少
        assertEquals(2, repository.all().size)
    }

    @Test
    fun `覆盖模式 旧事件被替换而不是叠加`() = runTest {
        val course = twoSessionsSameDayCourse()

        useCase(listOf(course), oneWeekSemester)
        val overwritten = useCase(listOf(course), oneWeekSemester, overwrite = true)

        assertEquals(2, overwritten.created)
        assertEquals(2, overwritten.deleted)
        assertEquals(2, repository.all().size)
    }

    // ==================== 3. 停课 ====================

    @Test
    fun `停课那天不产出事件`() = runTest {
        val course = Course(
            id = 3L,
            name = "线性代数",
            dayOfWeek = 1,
            startTime = 8 * 60,
            endTime = 8 * 60 + 45,
            color = 0xFF6750A4.toInt(),
            semester = oneWeekSemester.name,
            sessions = listOf(
                CourseSession(
                    id = 31L,
                    courseId = 3L,
                    dayOfWeek = 1,
                    startTime = 8 * 60,
                    endTime = 8 * 60 + 45,
                    sortOrder = 0,
                ),
            ),
        )
        val exception = CourseSessionException(
            courseId = 3L,
            date = SemesterDateResolver.toStartOfDayMillis(monday),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val result = useCase(listOf(course), oneWeekSemester, listOf(exception))

        assertEquals(0, result.created)
        assertTrue(repository.all().isEmpty())
    }

    // ==================== 4. 改期 ====================

    @Test
    fun `改期 事件落在新日期 键记原定时刻`() = runTest {
        val course = Course(
            id = 4L,
            name = "大学物理",
            dayOfWeek = 3,
            startTime = 10 * 60,
            endTime = 10 * 60 + 45,
            color = 0xFF6750A4.toInt(),
            semester = oneWeekSemester.name,
            sessions = listOf(
                CourseSession(
                    id = 41L,
                    courseId = 4L,
                    dayOfWeek = 3,
                    startTime = 10 * 60,
                    endTime = 10 * 60 + 45,
                    sortOrder = 0,
                ),
            ),
        )
        // 周三 10:00 那节 → 挪到周五 15:00
        val exception = CourseSessionException(
            courseId = 4L,
            date = SemesterDateResolver.toStartOfDayMillis(wednesday),
            type = CourseSessionExceptionType.MOVED,
            movedToDate = SemesterDateResolver.toStartOfDayMillis(friday),
            movedStartTime = 15 * 60,
            movedEndTime = 16 * 60,
        )

        val result = useCase(listOf(course), oneWeekSemester, listOf(exception))

        assertEquals(1, result.created)
        val event = repository.all().single()

        // 事件**落在新日期**，用的是**挪过去后的时段**
        val newDayStart = SemesterDateResolver.toStartOfDayMillis(friday)
        assertEquals(newDayStart, event.date)
        assertEquals(newDayStart + 15 * 60 * 60_000L, event.startTime)
        assertEquals(newDayStart + 16 * 60 * 60_000L, event.endTime)

        // 但幂等键记的是**原定时刻**（原定日期 + 原定开始分钟数），不是新日期
        val originalDayStart = SemesterDateResolver.toStartOfDayMillis(wednesday)
        assertEquals(originalDayStart + 10 * 60 * 60_000L, event.linkedCourseDate)
        assertNotEquals(event.date, event.linkedCourseDate)
    }

    // ==================== 5. 字段口径 ====================

    @Test
    fun `事件字段取自课程`() = runTest {
        val course = twoSessionsSameDayCourse().copy(
            color = 0xFF00FF00.toInt(),
            reminderMinutes = 30,
        )

        useCase(listOf(course), oneWeekSemester)

        val event = repository.all().first()
        assertEquals("高等数学", event.title)
        assertEquals(0xFF00FF00.toInt(), event.color)
        assertEquals(30, event.reminder)
        assertEquals(1L, event.linkedCourseId)
        assertEquals(SemesterDateResolver.toStartOfDayMillis(monday), event.date)
    }

    // ==================== helpers ====================

    private fun semester(start: LocalDate, end: LocalDate) = Semester(
        name = "2026-2027-1",
        startDate = SemesterDateResolver.toStartOfDayMillis(start),
        endDate = SemesterDateResolver.toStartOfDayMillis(end),
        isCurrent = true,
    )

    /** 一门课，周一有**两节**：8:00 和 10:00 */
    private fun twoSessionsSameDayCourse() = Course(
        id = 1L,
        name = "高等数学",
        dayOfWeek = 1,
        startTime = 8 * 60,
        endTime = 8 * 60 + 45,
        color = 0xFF6750A4.toInt(),
        semester = oneWeekSemester.name,
        sessions = listOf(
            CourseSession(
                id = 11L,
                courseId = 1L,
                dayOfWeek = 1,
                startTime = 8 * 60,
                endTime = 8 * 60 + 45,
                sortOrder = 0,
            ),
            CourseSession(
                id = 12L,
                courseId = 1L,
                dayOfWeek = 1,
                startTime = 10 * 60,
                endTime = 10 * 60 + 45,
                sortOrder = 1,
            ),
        ),
    )

    /** 取出库里所有事件（Fake 的 eventsState 是私有的，这里通过观察流拿） */
    private suspend fun FakeCalendarRepository.all(): List<Event> =
        observeEventsByMonthRange(0L, Long.MAX_VALUE).first()
}
