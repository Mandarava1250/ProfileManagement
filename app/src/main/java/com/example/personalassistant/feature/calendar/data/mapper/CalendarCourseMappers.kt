package com.example.personalassistant.feature.calendar.data.mapper

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.calendar.domain.util.projectToDay
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseWithSessionRow
import com.example.personalassistant.feature.timetable.data.mapper.toDomain
import com.example.personalassistant.feature.timetable.data.mapper.toDomainSession
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import java.time.LocalDate

/**
 * Phase 28 P6：把「课程 × 课时」的查询结果组装成**某一天的课程列表**
 *
 * ## 两个数据源
 *
 * - [joinedRows]：JOIN `course_sessions` 查出来的「这门课 + 它的那些课时」
 * - [mirroredCourses]：按主时段镜像查出来的课程 —— 用来兜底**没有课时记录的老课程**
 *   （老数据 / 旧备份导入的课，课时表里没有它的行）
 *
 * 两边按课程 id 合并：JOIN 出来的优先（它带真实课时），镜像的只补 JOIN 没覆盖到的。
 *
 * ## 返回的语义
 *
 * 一门课一条记录（`DayDetail.courses` 的口径），但
 * - 课程的三列镜像 = **这一天的第一个课时**
 * - 课程的 `sessions` = **这一天的那些课时**
 *
 * 这样 UI 层读 `course.startTime` 拿到的就是「这一天的课的时间」，
 * 按课时画块则读 `course.sessions`。
 *
 * ## Phase 30 P6.3：停课 / 改期
 *
 * 传了 [date] 和 [exceptions] 就按「这一天实际上要上哪些课」投影：
 * - **停课**：那天这门课不出现（日历 = 那天有什么安排）
 * - **改期**：原日期不出现；新日期多出一节
 *
 * ⚠️ [joinedRows] 必须包含这门课**全部**的课时（不能只含那一天的那几个）——
 * 改期挪来的那一节，要靠「原日期那天的课时」当锚点（时段、教师、地点都取自它）。
 * 所以调用方要查「全部星期的课时」而不是「这一天的课时」。
 *
 * @param joinedRows 按天 JOIN 出来的「课程 × 课时」行（**该课程的全部课时**）
 * @param mirroredCourses 按主时段镜像查出来的课程（老数据兜底）
 * @param dayOfWeek 1=周一 … 7=周日
 * @param weekNumber 第几周；null = 不按周次过滤（Phase 29 —— 周次在课时级，过滤在投影里做）
 * @param date 这一天的具体日期；null = 不应用例外
 * @param exceptions 课时例外（不区分课程 —— 内部按 courseId 过滤）
 * @param semesterStartDate 学期开始日；**只有改期跨周时才用得上** ——
 *   用来把改期课次的「原定日期」换算成「原定的那一周」（改期课次按**原周**判定）
 */
fun buildDayCourses(
    joinedRows: List<CourseWithSessionRow>,
    mirroredCourses: List<CourseEntity>,
    dayOfWeek: Int,
    weekNumber: Int? = null,
    date: LocalDate? = null,
    exceptions: List<CourseSessionException> = emptyList(),
    semesterStartDate: LocalDate? = null,
): List<Course> {
    // JOIN 出来的：一门课一个课时一行 → 按课程 id 分组成「这门课的课时」
    val rowsByCourse = joinedRows.groupBy { it.course.id }
    val fromJoin = rowsByCourse.values.map { rows ->
        rows.first().course.toDomain().copy(
            sessions = rows.map { it.toDomainSession() },
        )
    }

    // 老数据兜底：主时段镜像 == 这一天、且课时表里没有记录 → 用镜像兜底出单课时
    val fromMirror = mirroredCourses
        .filter { it.id !in rowsByCourse.keys }
        .map { it.toDomain() }

    return (fromJoin + fromMirror)
        .mapNotNull { it.projectToDay(dayOfWeek, weekNumber, date, exceptions, semesterStartDate) }
        .sortedBy { it.startTime }
}

/**
 * 逐日投影：算出区间内**每一天**各有几门课。
 *
 * ## 为什么要逐日
 *
 * 月汇总的课程角标以前是「按星期几分桶 + 用**今天所在的周次**摊到整月」——
 * 月初在第 3 周、月末在第 8 周时，整个月用的是**同一个周次**，
 * 跨周月份的角标会不准。
 *
 * 这里改成**每天单独投影一次**，周次按**那天**算（[SemesterDateResolver.weekNumberOf]）——
 * 与日视图的口径完全一致（同一个 [buildDayCourses]）。
 *
 * ## 性能
 *
 * 投影只吃已在内存里的数据（课程 / 镜像 / 例外），**不额外查库**。
 * 一个月 28~31 天 × 几十门课 = 几百次纯内存计算，毫秒级。
 *
 * @param dates 要算的日期（每天 00:00 的毫秒时间戳）
 * @return 日期 → 当天的课程数
 */
fun coursesPerDay(
    joinedRows: List<CourseWithSessionRow>,
    mirroredCourses: List<CourseEntity>,
    exceptions: List<CourseSessionException> = emptyList(),
    semesterStartDate: LocalDate? = null,
    dates: List<Long>,
): Map<Long, List<Course>> {
    // 没有当前学期 → 没有任何课程可属于这个月
    if (semesterStartDate == null) return dates.associateWith { emptyList() }
    return dates.associateWith { dateMillis ->
        val date = SemesterDateResolver.toLocalDate(dateMillis)
        // 学期开始之前的日期不属于任何一周 → 那天没课
        val weekNumber = SemesterDateResolver.weekNumberOf(date, semesterStartDate)
            ?: return@associateWith emptyList()
        buildDayCourses(
            joinedRows = joinedRows,
            mirroredCourses = mirroredCourses,
            dayOfWeek = date.dayOfWeek.value,
            weekNumber = weekNumber,
            date = date,
            exceptions = exceptions,
            semesterStartDate = semesterStartDate,
        )
    }
}

fun countCoursesPerDay(
    joinedRows: List<CourseWithSessionRow>,
    mirroredCourses: List<CourseEntity>,
    exceptions: List<CourseSessionException> = emptyList(),
    semesterStartDate: LocalDate? = null,
    dates: List<Long>,
): Map<Long, Int> = coursesPerDay(
    joinedRows = joinedRows,
    mirroredCourses = mirroredCourses,
    exceptions = exceptions,
    semesterStartDate = semesterStartDate,
    dates = dates,
).mapValues { (_, courses) -> courses.size }

/**
 * 把「课程 × 课时」的 JOIN 结果按星期几分桶（每门课一天一条）
 *
 * 月汇总用：一天有几门课 = 那天有几门课**有课时**（同一门课一天两个课时只算一门）。
 *
 * @param joinedRows 按天 JOIN 出来的「课程 × 课时」行
 * @param mirroredCourses 按主时段镜像查出来的课程（老数据兜底）
 * @return 星期几 → 当天的课程（domain）
 */
fun buildCoursesByDay(
    joinedRows: List<CourseWithSessionRow>,
    mirroredCourses: List<CourseEntity>,
): Map<Int, List<Course>> {
    val coursesById = (joinedRows.map { it.course } + mirroredCourses).associateBy { it.id }

    // 先按「这门课在哪些天有课时」分桶
    val courseIdsByDay = (1..7).associateWith { mutableSetOf<Long>() }
    joinedRows.forEach { row ->
        courseIdsByDay[row.sessionDayOfWeek]?.add(row.course.id)
    }
    // 老数据（课时表里没有记录）→ 按主时段镜像归到那天
    val joinedIds = joinedRows.map { it.course.id }.toSet()
    mirroredCourses.filter { it.id !in joinedIds }.forEach { course ->
        courseIdsByDay[course.dayOfWeek]?.add(course.id)
    }

    return courseIdsByDay.mapValues { (_, courseIds) ->
        courseIds.mapNotNull { coursesById[it] }.map { it.toDomain() }.sortedBy { it.startTime }
    }
}
