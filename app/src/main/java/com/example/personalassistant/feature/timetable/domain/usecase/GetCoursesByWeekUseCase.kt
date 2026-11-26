package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.util.CourseDaySessions
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import javax.inject.Inject

/**
 * 获取某学期指定周次的所有课程
 *
 * 课程按 dayOfWeek、startTime 排序；
 * 仅返回在该周次实际开课的课程（依据 Course.appliesToWeek）。
 *
 * ## Phase 28：课程带全部课时
 *
 * 走 [TimetableRepository.observeCoursesWithSessions] —— 返回的每门课都带着自己的课时列表，
 * 下游（日历周视图）要按课时画块，只给主时段镜像会漏掉「非第一个课时」那些时段。
 *
 * ## Phase 31 2.5：接入课时例外（停课 / 改期）
 *
 * 传了 [semesterStartDate] 就走新口径 —— 产出的是「**这一周实际上要上哪些课**」：
 * - **停课**：那一周里被停掉的那天不出现
 * - **改期**：原日期不出现；新日期多出一节（时段是例外里的那个）
 * - 周次按**课时**判（课时的 weeks 优先，空的回落课程级）
 * - 改期跨周时，改期课次按**原周**的周次规则判定
 *
 * 不传 [semesterStartDate] → 保持改造前的口径（只按课程级周次规则过滤）。
 * 没有学期就没有「具体日期」，例外无从谈起 —— 这是刻意的保守行为。
 *
 * ⚠️ 判定全部转调 [CourseDaySessions]（它转调唯一的真源
 * [com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier]），
 * 所以课表页 / 日历页 / 生成事件三条路径口径一致。
 */
class GetCoursesByWeekUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    operator fun invoke(
        semester: String,
        weekNumber: Int,
        semesterStartDate: LocalDate? = null,
        exceptions: List<CourseSessionException> = emptyList(),
    ): Flow<List<Course>> {
        return kotlinx.coroutines.flow.flow {
            repository.observeCoursesWithSessions(semester).collect { all ->
                emit(
                    if (semesterStartDate == null) {
                        all.filter { it.appliesToWeek(weekNumber) }
                            .sortedWith(compareBy({ it.dayOfWeek }, { it.startTime }))
                    } else {
                        all.mapNotNull { course ->
                            projectToWeek(course, weekNumber, semesterStartDate, exceptions)
                        }
                            .sortedWith(compareBy({ it.dayOfWeek }, { it.startTime }))
                    }
                )
            }
        }
    }

    /**
     * 把课程投影到「这一周」（周次 + 停课 / 改期都算上）
     *
     * @return 这一周没有课 → null
     */
    private fun projectToWeek(
        course: Course,
        weekNumber: Int,
        semesterStartDate: LocalDate,
        exceptions: List<CourseSessionException>,
    ): Course? {
        val myExceptions = exceptions.filter { it.courseId == course.id }
        val weekDates = (1..7).map {
            SemesterDateResolver.dateOfWeekday(weekNumber, it, semesterStartDate)
        }
        val sessions = mutableListOf<CourseSession>()
        for (date in weekDates) {
            for (item in CourseDaySessions.resolve(course, date, weekNumber, myExceptions, semesterStartDate)) {
                // 挪来的课，它的 [CourseSession.dayOfWeek] 是**原日期**的 ——
                // 统一改成这一周里它真正所在的那天，否则 UI 按星期几取课时就取不到它。
                sessions += item.session.copy(
                    dayOfWeek = date.dayOfWeek.value,
                    startTime = item.startTime,
                    endTime = item.endTime,
                )
            }
        }
        if (sessions.isEmpty()) return null
        val first = sessions.minBy { it.startTime }
        return course.copy(
            dayOfWeek = first.dayOfWeek,
            startTime = first.startTime,
            endTime = first.endTime,
            sessions = sessions,
        )
    }
}
