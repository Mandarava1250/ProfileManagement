package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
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
     * @param semesterStartDate 学期开始日；**只有改期跨周时才用得上** ——
     *   用来把「原定日期」换算成「原定的那一周」。
     *   null = 换算不了 → 改期课次退回按目标日期所在周判定（改造前的行为）。
     */
    fun resolve(
        course: Course,
        date: LocalDate,
        weekNumber: Int?,
        exceptions: List<CourseSessionException>,
        semesterStartDate: LocalDate? = null,
    ): List<ResolvedCourseSession> {
        // ⚠️ Applier 需要课程**完整**的课时列表才能找到「原日期那天最早的课时」，
        // 所以调用方传进来的 Course 必须带全部课时（不能只带这一天的那几个）。
        return CourseSessionExceptionApplier.resolve(course, date, exceptions)
            // 周次过滤：课时的 weeks 优先，空的回落课程级
            .filter { item ->
                weekNumber == null ||
                    WeeksRule.appliesToWeek(item.effectiveWeek(weekNumber, semesterStartDate), item.session.resolvedWeeks(course.weeks))
            }
            .sortedBy { it.startTime }
    }

    /**
     * 这个课次该按**哪一周**的周次规则判定
     *
     * ## 改期课次按**原周**判定（Phase 31 2.5）
     *
     * 挪来的那一节，它本来就是「原定日期那周」的一节课 ——
     * 例外本身就是**对那一周的偏离**。
     *
     * 所以拿目标日期所在周去判它是不对的：
     * 「周一 9:00 那节挪到下周三」→ 目标在第 10 周，
     * 而课程只上 1-8 周 → 按第 10 周判 → 这节课会**凭空消失**。
     * 按**原周**（第 9 周）判 → 它照常出现在下周三 ✓
     *
     * 换算不了原周（没有学期开始日）→ 退回按目标日期所在周判（改造前的行为）。
     */
    private fun ResolvedCourseSession.effectiveWeek(
        targetWeek: Int,
        semesterStartDate: LocalDate?,
    ): Int {
        if (!movedIn) return targetWeek
        val source = sourceDate ?: return targetWeek
        val start = semesterStartDate ?: return targetWeek
        return SemesterDateResolver.weekNumberOf(source, start) ?: targetWeek
    }
}
