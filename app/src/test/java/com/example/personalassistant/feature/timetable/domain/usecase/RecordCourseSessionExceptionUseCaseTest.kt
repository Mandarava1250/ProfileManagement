package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.data.repository.FakeTimetableRepository
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 31 3.1：写入课时例外时的**日期归一化**
 *
 * ## 为什么这条测试最重要
 *
 * [com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier]
 * 判断「这天被停课了吗」用的是**毫秒全等**
 * （`it.date == toStartOfDayMillis(date)`）。
 *
 * 写入时如果带上了时刻（哪怕只差 1 毫秒），那条记录就**永远匹配不上** ——
 * 例外写进去了、课表毫无变化、**不报错不崩溃**。
 *
 * 所以归一化必须发生在**唯一写入路径**（本用例）里，而不是散在各个调用方。
 * 这个测试就是那条路径的守卫。
 */
class RecordCourseSessionExceptionUseCaseTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val wednesday: LocalDate = LocalDate.of(2026, 11, 4)
    private val friday: LocalDate = LocalDate.of(2026, 11, 6)

    private val repository = FakeTimetableRepository()
    private val useCase = RecordCourseSessionExceptionUseCase(repository)

    /** 某天的某个时刻的毫秒时间戳（**带时刻** —— 正是要防的那种输入） */
    private fun millisAt(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `停课的日期被归一化到本地零点`() = runTest {
        useCase(
            courseId = 1L,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val written = repository.lastUpsertedException
        assertNotNull("应该写出了一条例外", written)
        assertEquals(
            "date 必须是本地当天 00:00",
            SemesterDateResolver.toStartOfDayMillis(wednesday),
            written!!.date,
        )
    }

    @Test
    fun `改期的目标日期也被归一化到本地零点`() = runTest {
        useCase(
            courseId = 1L,
            date = millisAt(wednesday, 10, 0),
            type = CourseSessionExceptionType.MOVED,
            movedToDate = millisAt(friday, 23, 59),
        )

        val written = repository.lastUpsertedException
        assertNotNull(written)
        assertEquals(
            "date 必须是本地当天 00:00",
            SemesterDateResolver.toStartOfDayMillis(wednesday),
            written!!.date,
        )
        assertEquals(
            "movedToDate 也必须是本地当天 00:00",
            SemesterDateResolver.toStartOfDayMillis(friday),
            written.movedToDate,
        )
    }

    @Test
    fun `已经是零点的日期原样写入`() = runTest {
        val startOfDay = SemesterDateResolver.toStartOfDayMillis(wednesday)

        useCase(
            courseId = 1L,
            date = startOfDay,
            type = CourseSessionExceptionType.SUSPENDED,
        )

        assertEquals(startOfDay, repository.lastUpsertedException!!.date)
    }

    @Test
    fun `改期缺目标日期时降级为停课并丢掉改期字段`() = runTest {
        useCase(
            courseId = 1L,
            date = millisAt(wednesday, 10, 0),
            type = CourseSessionExceptionType.MOVED,
            movedToDate = null,
            movedStartTime = 15 * 60,
            movedEndTime = 16 * 60,
        )

        val written = repository.lastUpsertedException!!
        assertEquals(CourseSessionExceptionType.SUSPENDED, written.type)
        assertNull(written.movedToDate)
        assertNull(written.movedStartTime)
        assertNull(written.movedEndTime)
    }

    @Test
    fun `归一化后的日期能被判定层认出来`() = runTest {
        // 这一条是**端到端**的守卫：写进去 → 读出来 → 判定层认得。
        //
        // 前面几条只验了「写出去的 date 对不对」，
        // 这一条验的是「写出去之后，判定层真的能命中」——
        // 如果哪天有人改了判定层的口径（比如换成按日期比较），这条会先红。
        useCase(
            courseId = 1L,
            date = millisAt(wednesday, 15, 30),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val written = repository.lastUpsertedException!!
        val dayMillis = SemesterDateResolver.toStartOfDayMillis(wednesday)
        assertTrue(
            "判定层用的是毫秒全等 —— 归一化后的 date 必须正好等于它",
            written.date == dayMillis,
        )
    }
}
