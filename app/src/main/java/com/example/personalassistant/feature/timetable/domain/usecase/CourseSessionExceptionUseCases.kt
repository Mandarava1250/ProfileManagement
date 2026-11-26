package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.util.toLocalStartOfDayMillis
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Phase 30 P6：课时例外（调课 / 请假）的用例层
 *
 * 课表是「每周重复」的规则，例外是**某一天的偏离**。
 * 用例层负责把「用户的一次调课意图」翻译成一条合法的例外记录。
 */

/**
 * 观察全部课时例外
 *
 * 课表页用它把例外叠加到正常课表上：停课的那天不显示，改期的那天挪到新位置。
 */
class ObserveCourseSessionExceptionsUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    operator fun invoke(): Flow<List<CourseSessionException>> =
        repository.observeCourseSessionExceptions()

    /**
     * 观察某段日期区间内的例外（**左闭右开**）
     *
     * 提醒调度用它把排提醒的窗口从「今天起 4 周」扩到「覆盖全部例外」——
     * 调课到第 5 周之后，那天的课也得响。
     */
    fun inRange(fromMillis: Long, toMillis: Long): Flow<List<CourseSessionException>> =
        repository.observeCourseSessionExceptionsInRange(fromMillis, toMillis)

    /** 观察某门课的全部例外 */
    fun byCourse(courseId: Long): Flow<List<CourseSessionException>> =
        repository.observeCourseSessionExceptionsByCourse(courseId)
}

/**
 * 记一条课时例外（调课 / 请假）
 *
 * ## 同一门课同一天只留一条
 *
 * 底层是 `(courseId, date)` 唯一索引 + `REPLACE` —— 再记一次会**替换**原来那条，
 * 而不是留下两条互相打架的记录（用户改了主意，把「停课」改成「改到周三」是常事）。
 *
 * ## 改期缺新日期时按**停课**处理
 *
 * 「改期」而没有目标日期，语义上等于「那天不上」——
 * 与其抛异常让整个页面崩掉，不如按停课处理。
 * 这个降级写在用例里，调用方不必自己判断。
 *
 * ## ⚠️ 写入前**必须**把日期归一化（Phase 31 3.1）
 *
 * [CourseSessionExceptionApplier] 判断「这天被停课了吗」用的是**毫秒全等**
 * （`it.date == toStartOfDayMillis(date)`）。
 *
 * 所以本用例是**唯一的写入路径**，归一化就放在这里 —— 收口在这一处，
 * 以后不管谁调、传进来的是带时刻的毫秒还是纯日期，写出去的都是
 * 「本地时区当天 00:00」。
 *
 * 为什么不放在调用方（UI / VM）归一化：那样每个调用方都得记得这件事，
 * 漏一个就是「例外写进去了但课表毫无变化」的静默 bug —— 不报错、不崩溃，
 * 用户完全无从察觉。本用例是唯一入口，在这里归一化才是**一次做对**。
 */
class RecordCourseSessionExceptionUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    suspend operator fun invoke(
        courseId: Long,
        date: Long,
        type: CourseSessionExceptionType,
        movedToDate: Long? = null,
        movedStartTime: Int? = null,
        movedEndTime: Int? = null,
        note: String? = null,
    ): Long {
        val effectiveType =
            if (type == CourseSessionExceptionType.MOVED && movedToDate == null) {
                CourseSessionExceptionType.SUSPENDED
            } else {
                type
            }
        // 归一化：先折到「本地日期」，再折到「本地当天 00:00」。
        // 对已经是 00:00 的值是幂等的，所以多折一次不会出错。
        val normalizedDate = toLocalStartOfDayMillis(date)
        val normalizedMovedToDate = movedToDate?.let { toLocalStartOfDayMillis(it) }
        return repository.upsertCourseSessionException(
            CourseSessionException(
                courseId = courseId,
                date = normalizedDate,
                type = effectiveType,
                // 降级成停课时，把改期字段一并丢掉 —— 留着会让渲染层以为「既停课又改期」
                movedToDate = if (effectiveType == CourseSessionExceptionType.MOVED) normalizedMovedToDate else null,
                movedStartTime = if (effectiveType == CourseSessionExceptionType.MOVED) movedStartTime else null,
                movedEndTime = if (effectiveType == CourseSessionExceptionType.MOVED) movedEndTime else null,
                note = note,
            )
        )
    }
}

/**
 * 撤销一条课时例外（撤调课 / 取消请假）
 *
 * 撤销后那天的课**回到正常规则** —— 例外只覆盖那一天，不改动课程本身。
 */
class RemoveCourseSessionExceptionUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    suspend operator fun invoke(id: Long) {
        repository.deleteCourseSessionException(id)
    }
}
