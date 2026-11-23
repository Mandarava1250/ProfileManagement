package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import java.time.LocalDate

/**
 * Phase 30 P6.3：课表 / 日历侧的「某一天实际上要上哪些课」
 *
 * ## 这一层只做一件事：在例外解析之上补**周次过滤**
 *
 * [CourseSessionExceptionApplier] 是「例外怎么改」的**唯一真源**：
 * 停课那天不上、改期那天多一节、挪来的那节跟当天原有的课**并存**。
 * 课表网格、日历投影、日程流、课程提醒闹钟全都调它 —— 四处口径天然一致。
 *
 * 但 Applier 的 `resolve` 只按「星期几」挑课时（它不知道周次），
 * 所以周次过滤必须由调用方补上 —— 这一层就只干这一件事，
 * 跟提醒调度那边（`Applier.resolve` 之后再来一道 `WeeksRule.appliesToWeek`）
 * 逐字一致。
 *
 * ## 为什么不再自己算「常规课」
 *
 * 之前这一层会绕开 Applier 自己挑一遍常规课，再把 Applier 结果里的
 * 「挪来的那节」补回去 —— 那是 Applier 还没改成并存语义时的补偿。
 * 现在 Applier 自己就返回「常规课 + 挪来的课」，再补一次就变成两节。
 *
 * 所以这里**只做过滤，不做增补** —— Applier 返回什么，这里就是什么。
 *
 * ## 停课 / 改期在两侧的差异
 *
 * - **日历 / 日程流**：停课的课**不出现**（那天就是没安排）
 * - **课表网格**：停课的课**仍然出现**（画成灰条）—— 用户要看得见「这节被停了」
 *
 * 这个差异由**调用方**决定，不在这一层：这一层只回答「实际上要上哪些课」。
 */
object CourseDaySessions {

    /**
     * 这门课在 [date] 实际上要上的课时（按开始时间升序）
     *
     * @param weekNumber 第几周；null = 不按周次过滤
     * @param exceptions 课时例外（不区分课程 —— Applier 内部按 courseId 过滤）
     */
    fun resolve(
        course: Course,
        date: LocalDate,
        weekNumber: Int?,
        exceptions: List<CourseSessionException>,
    ): List<ResolvedCourseSession> {
        // ⚠️ Applier 需要课程**完整**的课时列表才能找到「原日期那天最早的课时」，
        // 所以调用方传进来的 Course 必须带全部课时（不能只带这一天的那几个）。
        return CourseSessionExceptionApplier.resolve(course, date, exceptions)
            // 周次过滤：课时的 weeks 优先，空的回落课程级
            // 挪来的那一节沿用**原课时**的 weeks 规则 —— 跟提醒调度那边同口径。
            .filter {
                weekNumber == null ||
                    WeeksRule.appliesToWeek(weekNumber, it.session.resolvedWeeks(course.weeks))
            }
            .sortedBy { it.startTime }
    }
}
