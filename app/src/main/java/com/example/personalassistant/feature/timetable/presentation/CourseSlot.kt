package com.example.personalassistant.feature.timetable.presentation

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import com.example.personalassistant.feature.timetable.domain.util.CourseDaySessions
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 课表上要画的一个块 = 一门课的一个课时
 *
 * ## 为什么是「课时」而不是「课程」
 *
 * 改造前：一门课 = 一个上课时段（星期几 + 起止时间都长在课程身上）→ 课表上一门课画一个块。
 * 改造后（Phase 28）：一门课 = 课程本体 + N 个 [CourseSession]
 * （例：高等数学每周一 1-2 节、周三 3-4 节、周五 5-6 节），
 * 课表上**每个课时各占一块**。
 *
 * 同一门课的多个块用**同一个课程色**（取 [course] 的颜色），
 * 用户一眼能看出「这几个块是同一门课」——
 * 这是「一门课多课时」在视觉上唯一可靠的线索（块之间并不相连）。
 *
 * ## 点击行为
 *
 * 点任意一块都进**整门课**的编辑页（路由靠 [course] 的 id），
 * 而不是「只改这个课时」—— 那是批次 C（课程编辑页）的范围。
 *
 * @param course 这块属于哪门课
 * @param session 这块对应哪个课时（决定画在哪、画多高）
 * @param status 这块当前的例外状态（正常 / 已停课 / 已改期）
 * @param movedToDate 改期后的**目标日期**（epoch millis）
 */
data class CourseSlot(
    val course: Course,
    val session: CourseSession,
    val status: CourseSlotStatus = CourseSlotStatus.NORMAL,
    /**
     * 改期后的目标日期（epoch millis）。
     *
     * ## 口径
     *
     * - **原日期**那一块（被挪走的那天）：= 挪去了哪天 → UI 画「已改期至 11/6」
     * - **新日期**那一块（挪过去的那天）：= `null` → UI 画「已改期」
     * - 停课：`null`
     *
     * 靠「非空 = 原日期的块」区分两种改期块 ——
     * 网格和时间线不需要知道自己站在哪一天，就能画出对的标注。
     */
    val movedToDate: Long? = null,
)

/**
 * 一块课的状态（Phase 30 P6.3）
 *
 * ## 为什么停课的块**仍然要画出来**
 *
 * 日历那边停课的课直接消失（「那天没安排」），但课表不行：
 * 课表是「每周重复的规则」，用户要看得见「这周三这节被停了」，
 * 否则他只会觉得课表漏了一节课 —— 反而会去查是不是 App 出 bug 了。
 *
 * 所以停课的块画成**灰条 + 划线**：位置还在，只是告诉你那天不上。
 */
enum class CourseSlotStatus {
    /** 正常上课 */
    NORMAL,

    /** 已停课（那天不上）—— 网格里画成灰条 + 划线 */
    SUSPENDED,

    /**
     * 已改期
     *
     * 两种形态共用这一个状态，靠 [CourseSlot.movedToDate] 区分：
     * - 原日期那块（`movedToDate` 非空）：那天已经不上，标「已改期至 X」
     * - 新日期那块（`movedToDate` 为 null）：挪过来的那节，标「已改期」
     */
    MOVED,
}

/**
 * 这一块在界面上要标的文字（null = 正常，不用标）
 *
 * 网格和时间线共用 —— 两边对「这块怎么了」的说法必须一致，
 * 否则用户在网格看到「已改期」、在时间线看到「已停课」就懵了。
 *
 * @see CourseSlot.movedToDate
 */
fun CourseSlot.statusLabel(): String? = when (status) {
    CourseSlotStatus.NORMAL -> null
    CourseSlotStatus.SUSPENDED -> "已停课"
    // movedToDate 非空 = 原日期那块（标出挪去了哪天）；为 null = 挪过来的那块
    CourseSlotStatus.MOVED -> movedToDate?.let { "已改期至 ${formatShortDate(it)}" } ?: "已改期"
}

/** 「2026-11-06」→「11/6」—— 网格里只有 60dp 宽，长日期放不下 */
private fun formatShortDate(millis: Long): String =
    SemesterDateResolver.toLocalDate(millis).format(SHORT_DATE_FORMATTER)

private val SHORT_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M/d", Locale.CHINA)

/**
 * 把课程列表摊平成课时块（Phase 28 P5）
 *
 * - 再把每门课摊平成它的各个课时（[Course.effectiveSessions]）
 *   —— 没有课时记录的老数据由 `effectiveSessions` 用主时段镜像兜底出一个课时，
 *   所以**一门课至少占一块**，不会从课表上凭空消失
 * - 排序：先按星期的星期几，再按开始时间
 *
 * ## Phase 29：周次过滤落到**课时**粒度
 *
 * 同一门课的不同上课时段可能不是每周都上 ——
 * 课时的 `weeks` 优先，没有自己的周次才回落课程级的。
 *
 * 所以这里是「先摊平成课时，再按每个课时自己的周次过滤」——
 * 整门课一起过滤的话，「周一 1-4 周 + 周三 5-16 周」这种课在第 5 周会整门都不显示，
 * 而周三那节其实是要上的。
 *
 * ## Phase 30 P6.3：叠加停课 / 改期
 *
 * 例外是按**具体日期**定义的（「2026-11-04 这门课停课」），而课表是按**周次**渲染的。
 * 中间缺一次换算：`学期开始日 + (weekNumber - 1) 周 + 星期几` → 具体日期。
 * 这就是 [semesterStartDate] 的用处 —— 它由 [SemesterDateResolver.dateOfWeekday] 换算。
 *
 * ⚠️ **没有学期就没有日期** —— [semesterStartDate] 为 null 时**不应用例外**，
 * 保持改造前的行为（老数据 / 没建学期的用户看不到任何调课）。
 *
 * ## 「实际上要上的课」和「幽灵块」是两块不同的东西
 *
 * - **实际上要上的课**（①）：周次规则 + 停课 / 改期都算上，由 [CourseDaySessions] 判定。
 *   挪来的那节跟当天原有的课**并存**。
 * - **幽灵块**（②）：那天本来有、但被例外拿掉的课 —— 停课 / 被挪走的，**画成灰条**。
 *   日历那边不画这个（那天就是没安排），课表要画（用户要看得见「这节被停了」）。
 *
 * 抽成顶层函数是为了能直接写 JVM 单测（渲染层的 Compose 代码测不了）。
 */
fun List<Course>.toCourseSlots(
    weekNumber: Int,
    semesterStartDate: LocalDate? = null,
    exceptions: List<CourseSessionException> = emptyList(),
): List<CourseSlot> {
    // 没有学期 → 没有「具体日期」→ 例外无从谈起 → 保持原有行为
    if (semesterStartDate == null) {
        return flatMap { course ->
            course.effectiveSessions
                .filter { WeeksRule.appliesToWeek(weekNumber, it.resolvedWeeks(course.weeks)) }
                .map { session -> CourseSlot(course, session) }
        }
            .sortedWith(compareBy({ it.session.dayOfWeek }, { it.session.startTime }))
    }

    // 本周七天（学期开始日 + (weekNumber - 1) 周 + 星期几）
    //
    // ⚠️ 不能拿「本周周一」推算 —— 用户手动翻到第 5 周时，本周周一是不变的。
    // 只有「学期开始日 + 周次」这一条路能算出**当前显示的这一周**的真实日期。
    val weekDates = (1..7).map {
        SemesterDateResolver.dateOfWeekday(weekNumber, it, semesterStartDate)
    }

    val slots = mutableListOf<CourseSlot>()
    for (course in this) {
        val myExceptions = exceptions.filter { it.courseId == course.id }
        for (date in weekDates) {
            // ===== ① 这天实际上要上的课 =====
            //
            // 判定全部交给 [CourseDaySessions]（它转调唯一的真源
            // [com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier]）：
            // - 停课 / 被挪走的那天 → 这门课没有课时
            // - 挪来的那节 **跟当天原有的课并存**（高数周一/三/五，把周三那节挪到周五
            //   → 周五有两节：周五原生那节 + 挪来那节）
            for (item in CourseDaySessions.resolve(course, date, weekNumber, myExceptions)) {
                val session = if (item.movedIn) {
                    // 挪来的课：星期几 / 时段都要换成**目标日期**的 ——
                    // 网格按 `session.dayOfWeek` 分列，不换就落到原日期那一列去了
                    item.session.copy(
                        dayOfWeek = date.dayOfWeek.value,
                        startTime = item.startTime,
                        endTime = item.endTime,
                    )
                } else {
                    item.session
                }
                slots += CourseSlot(
                    course = course,
                    session = session,
                    // 挪来的课就是被改期的那一节 —— 标 MOVED
                    status = if (item.movedIn) CourseSlotStatus.MOVED else CourseSlotStatus.NORMAL,
                    // 它已经在目标日期上了 → 没有「还要挪去哪」
                    movedToDate = null,
                )
            }

            // ===== ② 「幽灵块」：这天这门课被停课 / 被挪走了 =====
            //
            // ① 里 resolve 出来的是「实际上要上的课」——被停课 / 被挪走的那天是空的。
            // 但课表要**看得见**这件事，所以这里把原来的块再画一个（带状态）。
            //
            // ⚠️ 这不是「补回」—— ① 已经包含了挪来的那节，
            // 这里补的是**那天本来就有、但被例外拿掉的那节**，状态是灰条 / 已改期。
            val exception = myExceptions.firstOrNull {
                it.date == SemesterDateResolver.toStartOfDayMillis(date)
            } ?: continue
            // 同日改期（只改了时间、没改日子）：位置没变 ——
            // ① 已经画了挪过去的那一节，这里再画一个就重复了
            val target = exception.movedToDate?.let { SemesterDateResolver.toLocalDate(it) }
            if (exception.type == CourseSessionExceptionType.MOVED && target == date) continue

            for (session in course.effectiveSessions) {
                if (session.dayOfWeek != date.dayOfWeek.value) continue
                if (!WeeksRule.appliesToWeek(weekNumber, session.resolvedWeeks(course.weeks))) continue
                slots += CourseSlot(
                    course = course,
                    session = session,
                    status = if (exception.type == CourseSessionExceptionType.SUSPENDED) {
                        CourseSlotStatus.SUSPENDED
                    } else {
                        CourseSlotStatus.MOVED
                    },
                    // 改期 → 挪去了哪天；停课 → 没有目标日期
                    movedToDate = exception.movedToDate,
                )
            }
        }
    }
    return slots.sortedWith(compareBy({ it.session.dayOfWeek }, { it.session.startTime }))
}
