package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.WeeksOverlap
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks

/**
 * 一对「撞上了」的课时
 *
 * @param theirSession 对方那个撞上的课时
 * @param weeks 两边的**公共周次**（冲突发生在哪些周）
 */
data class SessionConflictMatch(
    val theirSession: CourseSession,
    val weeks: WeeksOverlap,
)

/**
 * 课次冲突的**唯一判定处**（Phase 31 2.5）
 *
 * ## 为什么要有它
 *
 * 冲突检测有两个消费方：
 * - Repository 的 `findSessionConflicts`（决定「哪些门课撞了」）
 * - `UpsertCourseUseCase`（决定「撞的是哪个课时 + 撞在哪些周」）
 *
 * 两边各写一遍判定，早晚会对不上 —— Repository 说撞了、UseCase 却找不到撞的课时，
 * 那种 bug 极难排查。所以判定收口在这里，两边都调它。
 *
 * ## 判定口径
 *
 * 1. **时间重叠**：星期几相同 且 时段相交（`CourseSession.overlaps`）
 * 2. **周次相交**：两份周次规则必须有公共周次（`WeeksRule.overlap`）
 *    - 「1-8 周」和「9-16 周」→ 公共周次为空 → **不算冲突**
 *    - 两边都是「全学期」→ 公共周次 = 全学期 → **算冲突**（保持改造前的行为）
 * 3. **具体周次收窄**（可选）：传了 [weekNumber] 时，公共周次里必须**包含**这一周
 *
 * ## 为什么周次相交是**必要条件**
 *
 * 「1-8 周」和「9-16 周」两门课一次都没同时上过 ——
 * 判成冲突是**误报**，用户会被拦住不让保存一门根本不会撞的课。
 *
 * ## 课时兜底
 *
 * 对方课程用 [Course.effectiveSessions] —— 没有课时记录的老数据用主时段镜像兜底出一个课时。
 * 不兜底的话，老课程**永远**检测不到冲突（`any {}` 对空集合恒为 false）。
 */
object SessionConflictMatcher {

    /**
     * 找出「我的这一节」与「对方这些课时」里**第一对**真正撞上的组合
     *
     * @param session 我方课时
     * @param sessionWeeks 我方这一节的周次规则（**已含**「课时自己的 weeks 优先、否则回落课程级」的解析）
     * @param theirCourse 对方课程
     * @param weekNumber 具体周号；null = 只要求「周次规则有交集」，不做「这一周」的收窄
     * @return 撞上的组合；没撞 → null
     */
    fun findMatch(
        session: CourseSession,
        sessionWeeks: String?,
        theirCourse: Course,
        weekNumber: Int? = null,
    ): SessionConflictMatch? {
        for (their in theirCourse.effectiveSessions) {
            if (!their.overlaps(session)) continue
            val theirWeeks = their.resolvedWeeks(theirCourse.weeks)
            val overlap = WeeksRule.overlap(sessionWeeks, theirWeeks)
            // 周次没有公共部分 → 这两节一次都不会同时上 → 不算冲突
            if (!overlap.isConflicting) continue
            // 已知具体周号 → 双方都要在**这一周**真的上课才算撞
            if (weekNumber != null) {
                if (!WeeksRule.appliesToWeek(weekNumber, sessionWeeks)) continue
                if (!WeeksRule.appliesToWeek(weekNumber, theirWeeks)) continue
            }
            return SessionConflictMatch(theirSession = their, weeks = overlap)
        }
        return null
    }
}
