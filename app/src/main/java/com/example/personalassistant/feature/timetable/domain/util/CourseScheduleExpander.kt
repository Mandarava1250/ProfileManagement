package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.model.Semester
import java.time.LocalDate

/**
 * 一门课的一个**课次**（= 某一天真的要在某个时段上的那一节课）
 *
 * @param date 这一节课**实际所在**的日期（改期后是新日期）
 * @param session 承载这个时段的课时
 * @param startMinute 当天分钟数（0-1439）—— 实际开始的时刻
 * @param endMinute 当天分钟数（0-1439）—— 实际结束的时刻
 * @param originalDate 这一节课的**原定日期**（幂等键要用它）
 */
data class ScheduledLesson(
    val date: LocalDate,
    val session: CourseSession,
    val startMinute: Int,
    val endMinute: Int,
    val originalDate: LocalDate,
)

/**
 * 把「一门课 + 一个学期」展开成这个学期里这门课的**全部课次**（Phase 30 P6.4）
 *
 * ## 为什么不用 RecurrenceExpander
 *
 * 日历的重复事件走 RRULE（`FREQ=WEEKLY;BYDAY=MO,WE`），但 **RRULE 表达不了断档周次** ——
 * 「1-8,10-16 周」这种「中间空一周」是课表常态（单双周、寒暑假、实验课调整）。
 * 硬套 RRULE 只能拆成两条规则，边界一旦算错就整学期错位。
 *
 * 所以这里老老实实**逐周遍历** + `WeeksRule.appliesToWeek` 判定 ——
 * 跟课表渲染（`toCourseSlots`）、日历投影（`CourseDayProjection`）用的是同一套判定。
 *
 * ## 展开规则
 *
 * 1. 遍历学期内的每一周（1..学期总周数）和每一个星期几（周一 ~ 周日），
 *    用 [SemesterDateResolver.dateOfWeekday] 把「周次 + 星期几」换算成**具体日期**
 * 2. 落在学期结束日之后的日期**不产出**（学期开始日之前不可能出现 ——
 *    `dateOfWeekday` 保证结果 ≥ 学期开始日）
 * 3. 每天的「实际上要上的课」交给 [CourseDaySessions] 判定 ——
 *    它是 P6.3 建立的唯一真源（例外 + 周次规则），
 *    所以**日历上看到的课、提醒闹钟响的课、这里展开出来的课次，三者天然一致**
 * 4. **停课**那节不产出；**改期**那节产出，但落在**新日期**上，
 *    而 [ScheduledLesson.originalDate] 仍记着**原定日期**（幂等键要用）
 */
object CourseScheduleExpander {

    /**
     * 展开一门课在一个学期里的全部课次
     *
     * @param course 课程（必须带**全部**课时 —— 改期的锚点要从完整课时表里找）
     * @param semester 学期（决定周次范围与日期边界）
     * @param exceptions 课时例外（停课 / 改期）
     */
    fun expand(
        course: Course,
        semester: Semester,
        exceptions: List<CourseSessionException> = emptyList(),
    ): List<ScheduledLesson> {
        val semesterStart = SemesterDateResolver.toLocalDate(semester.startDate)
        val semesterEnd = SemesterDateResolver.toLocalDate(semester.endDate)
        val totalWeeks = SemesterDateResolver.totalWeeks(semester.startDate, semester.endDate)

        val lessons = mutableListOf<ScheduledLesson>()
        for (week in 1..totalWeeks) {
            for (dayOfWeek in 1..7) {
                val date = SemesterDateResolver.dateOfWeekday(week, dayOfWeek, semesterStart)
                // 学期结束日之后不产出（最后一周常常跨过学期末尾）
                if (date > semesterEnd) continue

                // 判定全部委托给 P6.3 的唯一真源（例外 + 周次规则）
                for (item in CourseDaySessions.resolve(course, date, week, exceptions)) {
                    lessons += ScheduledLesson(
                        date = date,
                        session = item.session,
                        startMinute = item.startTime,
                        endMinute = item.endTime,
                        // 挪过来的那节：原定日期在**例外记录**里，不在这一天
                        originalDate = if (item.movedIn) {
                            movedOriginalDate(course, date, exceptions) ?: date
                        } else {
                            date
                        },
                    )
                }
            }
        }
        return lessons.sortedWith(compareBy({ it.date }, { it.startMinute }))
    }

    /**
     * 「挪到 [targetDate] 的那一节」原本是哪一天
     *
     * 挪来的课在目标日期上是「多出来的一节」，[CourseDaySessions] 只告诉我们它是从别处挪来的，
     * 没告诉我们是从哪天挪来的 —— 那个信息在**例外记录**里（`date` = 原定日期）。
     *
     * 口径跟 [CourseSessionExceptionApplier] 一致：取**第一条**挪到这一天的改期例外。
     */
    private fun movedOriginalDate(
        course: Course,
        targetDate: LocalDate,
        exceptions: List<CourseSessionException>,
    ): LocalDate? =
        exceptions
            .firstOrNull {
                it.courseId == course.id &&
                    it.type == CourseSessionExceptionType.MOVED &&
                    it.movedToDate != null &&
                    SemesterDateResolver.toLocalDate(it.movedToDate) == targetDate
            }
            ?.date
            ?.let { SemesterDateResolver.toLocalDate(it) }
}
