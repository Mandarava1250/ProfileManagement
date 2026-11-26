package com.example.personalassistant.feature.calendar.domain.util

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import com.example.personalassistant.feature.timetable.domain.util.CourseDaySessions
import java.time.LocalDate

/**
 * Phase 28 P6：课程「投影到某一天」
 *
 * ## 为什么需要投影
 *
 * `Course` 上的 `dayOfWeek / startTime / endTime` 三列是**主时段镜像**
 * （= 第一个课时的星期几与时间）。一门课有多个课时时，
 * 光看这三列**只知道它第一个课时在哪**——
 * 主时段在周一、还有一个课时在周三的课，在周三的日历上就「不见了」。
 *
 * 所以日历这一侧统一走「按课时查 → 投影到这一天」：
 * - [sessionsOn] 取这门课在这一天的**全部课时**
 * - [projectToDay] 把课程投影成「这一天的课程」：
 *   三列镜像改成**这一天的第一个课时**，课时列表也只留这一天的那些
 *
 * 投影之后，UI 层读 `course.startTime / endTime` 拿到的就是「这一天的课的时间」，
 * 不用再关心主时段镜像那套口径。
 */

/**
 * 一门课在指定星期的**全部课时**
 *
 * - 有课时记录 → 过滤出那一天的那些
 * - 没有课时记录（老数据 / 旧备份导入）→ [Course.effectiveSessions] 用主时段镜像兜底出一个，
 *   所以只有镜像那一天才匹配得上
 *
 * @param dayOfWeek 1=周一 … 7=周日
 */
fun Course.sessionsOn(dayOfWeek: Int): List<CourseSession> =
    effectiveSessions.filter { it.dayOfWeek == dayOfWeek }

/**
 * 把课程投影到某一天：一门课一条记录
 *
 * - 三列镜像（dayOfWeek / startTime / endTime）= **这一天的第一个课时**
 * - [Course.sessions] = 这一天的那些课时（渲染层按它一个课时画一个块）
 *
 * ## Phase 29：weekNumber —— 按**周次**再过滤一遍课时
 *
 * 同一门课的不同上课时段可能不是每周都上（课时的 `weeks` 优先，没有才回落课程级）。
 * 传了 [weekNumber] 就只留下「这一周真的上」的课时；
 * 这一周一个课时都不上 → 返回 null（这天没这门课）。
 *
 * ## Phase 30 P6.3：date + exceptions —— 按「这一天实际上要上哪些课」投影
 *
 * 例外（停课 / 改期）是按**具体日期**定义的，而这里原来只拿得到「星期几」——
 * 没有日期就不知道那天有没有停课、有没有课被挪过来。
 *
 * 传了 [date] 和 [exceptions] 就走新口径（[CourseDaySessions]）：
 * - **停课**：那天这门课**不出现**（日历是「那天有什么安排」，停课 = 那天没安排）
 * - **改期**：原日期**不出现**；新日期**多出一节**（时段是例外里的那个），
 *   跟新日期原生就有的课**并存**
 *
 * ⚠️ 跟课表网格**故意不一样**：网格上停课的课仍然画出来（灰条），
 * 用户要看得见「这节被停了」；日历上不画 —— 那天确实没安排。
 *
 * @param dayOfWeek 1=周一 … 7=周日
 * @param weekNumber 第几周；null = 不按周次过滤（这一周的所有课时都算）
 * @param date 这一天的具体日期；null = 不应用例外（改造前的行为）
 * @param exceptions 课时例外（不区分课程 —— 内部按 courseId 过滤）
 * @param semesterStartDate 学期开始日；**只有改期跨周时才用得上** ——
 *   用来把改期课次的「原定日期」换算成「原定的那一周」（改期课次按**原周**判定）。
 * @return 这一天没有课 → null
 */
fun Course.projectToDay(
    dayOfWeek: Int,
    weekNumber: Int? = null,
    date: LocalDate? = null,
    exceptions: List<CourseSessionException> = emptyList(),
    semesterStartDate: LocalDate? = null,
): Course? {
    // ===== Phase 30 P6.3：按「这一天实际上要上哪些课」投影 =====
    if (date != null && exceptions.isNotEmpty()) {
        val resolved = CourseDaySessions.resolve(this, date, weekNumber, exceptions, semesterStartDate)
        if (resolved.isEmpty()) return null
        // 挪来的课，它的 [CourseSession.dayOfWeek] 是**原日期**的 ——
        // 这里统一改成这一天的星期几，否则 UI 按星期几取课时就取不到它。
        val daySessions = resolved.map { item ->
            item.session.copy(
                dayOfWeek = dayOfWeek,
                startTime = item.startTime,
                endTime = item.endTime,
            )
        }
        val first = daySessions.minBy { it.startTime }
        return copy(
            dayOfWeek = dayOfWeek,
            startTime = first.startTime,
            endTime = first.endTime,
            sessions = daySessions,
        )
    }

    // ===== 改造前的口径 =====
    val daySessions = sessionsOn(dayOfWeek)
        .filter { weekNumber == null || WeeksRule.appliesToWeek(weekNumber, it.resolvedWeeks(weeks)) }
    if (daySessions.isEmpty()) return null
    val first = daySessions.minBy { it.startTime }
    return copy(
        dayOfWeek = dayOfWeek,
        startTime = first.startTime,
        endTime = first.endTime,
        sessions = daySessions,
    )
}

/**
 * 把一批课程投影到某一天（过滤掉那天没课的）
 */
fun List<Course>.projectToDay(dayOfWeek: Int): List<Course> =
    mapNotNull { it.projectToDay(dayOfWeek) }
