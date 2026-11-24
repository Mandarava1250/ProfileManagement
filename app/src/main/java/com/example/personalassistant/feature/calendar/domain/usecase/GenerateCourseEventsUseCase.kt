package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.Semester
import com.example.personalassistant.feature.timetable.domain.util.CourseScheduleExpander
import com.example.personalassistant.feature.timetable.domain.util.ScheduledLesson
import javax.inject.Inject

/**
 * 生成结果
 *
 * @param created 实际新建的事件数
 * @param skipped 因为「已存在」而跳过的数（增量模式下才有意义）
 * @param deleted 覆盖模式下删掉的旧事件数
 */
data class GenerateCourseEventsResult(
    val created: Int,
    val skipped: Int,
    val deleted: Int = 0,
)

/**
 * Phase 30 P6.4：「课程 → 日历事件」一键生成
 *
 * ## 幂等键 = (课程, 这一节课的原定时刻)
 *
 * 事件上带两列：`linkedCourseId`（哪门课）+ `linkedCourseDate`（这一节课的**原定时刻**）。
 *
 * ⚠️ **为什么 `linkedCourseDate` 存的是「时刻」而不是「日期」**：
 * 一门课同一天可能有**两个课时**（周一 8:00 与 10:00）。
 * 如果键只用 `(课程, 原定日期)`，这两节会撞成同一个键 ——
 * 第二次生成时其中一节就被当成「已存在」跳过，那节课**永远出不来**。
 * 把开始分钟数编进去，键才是 `(课程, 这一次课)` 粒度。
 *
 * 用**原定时刻**而不是「事件实际所在的那一天」还有个好处：
 * 改期之后事件落在新日期上，但键不变 ——
 * 用户把「周三那节改到周五」又改回「周三」，键还是同一个，
 * 事件被复用而不是堆出一份新的。
 *
 * ## 两种模式
 *
 * - **增量**（默认）：已存在的键跳过，只补新的
 * - **覆盖**：先删掉这些课程已有的全部事件，再整批重写
 *   （课表改了、但事件是旧的 —— 比如加了一节课时，就得覆盖才能反映出来）
 *
 * ## 事件字段口径
 *
 * - `title` = 课程名
 * - `date` = 事件**所在日期**当天 00:00（改期后是新日期）
 * - `startTime` / `endTime` = 绝对毫秒（所在日期 00:00 + 当天分钟数）
 * - `color` = 课程色（跟课表上的块同色，用户一眼认得出）
 * - `reminder` = 课程的课前提醒分钟数
 * - `linkedCourseId` / `linkedCourseDate` = 幂等键
 * - `note` / `categoryId` 留空（课程事件不归分类，也不塞备注）
 */
class GenerateCourseEventsUseCase @Inject constructor(
    private val calendarRepository: CalendarRepository,
) {

    /**
     * 把一批课程在一个学期里的全部课次生成成日历事件
     *
     * @param courses 要生成的课程（必须带**全部**课时）
     * @param semester 学期（决定展开出来的周次范围与日期边界）
     * @param exceptions 课时例外（停课 / 改期）
     * @param overwrite true = 覆盖模式（先删该课程已有事件再生成）
     */
    suspend operator fun invoke(
        courses: List<Course>,
        semester: Semester,
        exceptions: List<CourseSessionException> = emptyList(),
        overwrite: Boolean = false,
    ): GenerateCourseEventsResult {
        if (courses.isEmpty()) return GenerateCourseEventsResult(0, 0)

        // ① 展开成课次 → 转成待写的事件
        val candidates = courses.flatMap { course ->
            CourseScheduleExpander.expand(course, semester, exceptions)
                .map { lesson -> lesson.toEvent(course) }
        }
        if (candidates.isEmpty()) return GenerateCourseEventsResult(0, 0)

        // ② 覆盖模式：先把这批课程已有的事件全删掉，再整批重写
        //
        // 删除和写入**必须原子** —— 中途失败会留下「这门课的事件没了但没重建」的状态，
        // 用户一学期的课从日历上凭空消失，而且没有任何提示能告诉他发生了什么。
        // 所以用 [CalendarRepository.replaceEventsByCourse]（删 + 插一个事务），不拆成两步。
        if (overwrite) {
            var deleted = 0
            var created = 0
            for (course in courses) {
                val own = candidates.filter { it.linkedCourseId == course.id }
                // 先数一下旧的有多少（给用户一个「覆盖了 N 个」的反馈）
                deleted += calendarRepository.findEventsByCourse(course.id).size
                // ⚠️ own 为空也要调 —— 这门课这个学期一节课都没有，
                // 但它可能还有**旧学期**留下的事件，得一并清掉
                created += calendarRepository.replaceEventsByCourse(course.id, own).size
            }
            return GenerateCourseEventsResult(created = created, skipped = 0, deleted = deleted)
        }

        // ③ 增量模式：已存在的键跳过
        //
        // 「已存在」= 库里已经有一个 (linkedCourseId, linkedCourseDate) 相同的事件。
        val existingKeys = hashSetOf<Pair<Long, Long>>()
        for (course in courses) {
            for (event in calendarRepository.findEventsByCourse(course.id)) {
                val courseId = event.linkedCourseId ?: continue
                val courseDate = event.linkedCourseDate ?: continue
                existingKeys += courseId to courseDate
            }
        }
        val toInsert = candidates.filter { event ->
            val courseId = event.linkedCourseId ?: return@filter false
            val courseDate = event.linkedCourseDate ?: return@filter false
            (courseId to courseDate) !in existingKeys
        }

        if (toInsert.isEmpty()) {
            return GenerateCourseEventsResult(created = 0, skipped = candidates.size)
        }
        val ids = calendarRepository.addEvents(toInsert)
        return GenerateCourseEventsResult(
            created = ids.size,
            skipped = candidates.size - toInsert.size,
        )
    }
}

/**
 * 一个课次 → 一个日历事件
 *
 * @see GenerateCourseEventsUseCase 的「事件字段口径」
 */
private fun ScheduledLesson.toEvent(course: Course): Event {
    val dayStart = SemesterDateResolver.toStartOfDayMillis(date)
    val originalDayStart = SemesterDateResolver.toStartOfDayMillis(originalDate)
    return Event(
        title = course.name,
        date = dayStart,
        startTime = dayStart + startMinute * MILLIS_PER_MINUTE,
        endTime = dayStart + endMinute * MILLIS_PER_MINUTE,
        color = course.color,
        reminder = course.reminderMinutes,
        // 幂等键：原定时刻（不是原定日期！）
        //
        // [session] 对挪来的课来说是「原日期那天最早的课时」——
        // 它的 startTime 就是这一节课**原本**的开始时刻，正是幂等键要的那个。
        linkedCourseId = course.id,
        linkedCourseDate = originalDayStart + session.startTime * MILLIS_PER_MINUTE,
        note = null,
        categoryId = null,
    )
}

private const val MILLIS_PER_MINUTE = 60_000L
