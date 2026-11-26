package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import java.time.LocalDate

/**
 * 某门课在**某一天**实际要上的一个课时
 *
 * @param session 承载这个时段的原始课时（改期挪来时是「原日期那天」的课时）
 * @param startTime 当天分钟数（0-1439）—— 改期后可能跟 [session.startTime] 不同
 * @param endTime 当天分钟数（0-1439）
 * @param movedIn 这个课时是**从别的日期挪过来的**（而不是这一天本来就有）
 * @param sourceDate 改期课次的**原定日期**（Phase 31 2.5）；不是改期来的 → null
 * @param sourceExceptionId 改期课次来自**哪一条例外记录**（Phase 31 3.1）；不是改期来的 → null
 *
 * ## 为什么要有 sourceDate
 *
 * 改期挪来的课在目标日期上是「多出来的一节」，
 * 想知道它「本来是哪一天」只能回头查例外记录 ——
 * 而目标日期上可能有**多条**改期记录（两天分别挪到同一天），
 * 靠「目标日期」反查是查不准的。
 *
 * 所以解析的时候就把原定日期**带在结果里**（每条改期记录各带各的），
 * 下游（生成日历事件的幂等键）直接取，不用再猜。
 *
 * ## 为什么要有 sourceExceptionId
 *
 * 「取消这条例外」需要的是例外的**行 id**，不是日期 ——
 * 用户在目标日期上看到的是「挪过来的那一节」，要撤销的却是**原定日期**那条记录。
 * 只带 sourceDate 的话，调用方还得拿 (courseId, sourceDate) 再回去查一遍，
 * 而 (courseId, date) 唯一索引保证「一门课一天一条」—— 查得到，但那是**第二次**查，
 * 还得处理「查回来的是不是同一条」的判断。
 *
 * 直接把 id 带在结果里，调用方拿到就能用。
 */
data class ResolvedCourseSession(
    val session: CourseSession,
    val startTime: Int,
    val endTime: Int,
    val movedIn: Boolean = false,
    val sourceDate: LocalDate? = null,
    val sourceExceptionId: Long? = null,
)

/**
 * 课时例外的解析器 —— 「课表规则 + 例外」→ 「某一天实际要上的课时」
 *
 * ## 为什么要有这一层
 *
 * 「停课 / 改期」这件事有**三个互不相干的消费方**：
 * - 课表网格与时间线（要显示停课标记、把改期后的课挪到新的一天）
 * - 日历投影与日程流（要按日期过滤）
 * - 课程提醒闹钟（停课不响、改期要挪到新日期响）
 *
 * 三处各写一遍判定，三处就会慢慢对不上 —— 所以判定收敛到这里，
 * 三个消费方都调它。
 *
 * ## 粒度：一条例外 = 这门课这一天的**全部**课时
 *
 * 数据库层用 `(courseId, date)` 唯一索引 —— 一门课一天最多一条例外。
 * 所以：
 * - **停课**：这一天这门课的**所有**课时都不上
 * - **改期**：这一天这门课的**所有**课时**合并成一节**，挪到 [CourseSessionException.movedToDate]
 *   的 `[movedStartTime, movedEndTime]`
 *
 * ⚠️ 已知限制：一天有两节课时时，记一条「改期」会把两节一起挪走、挤到同一个时段。
 * 要支持「只挪其中一节」，得把例外的唯一键从 `(courseId, date)` 改成
 * `(courseId, date, sessionId)` —— 那是一次 schema 变更，本批不做。
 *
 * ## 改期后的时段
 *
 * 一条改期例外只有一个 `movedStartTime` / `movedEndTime`，
 * 所以挪过去的是**一节**（不是原日期那天的 N 节）。
 * 它的「锚」是原日期那天**最早**的那个课时 —— 锚的 `sortOrder`
 * 会被闹钟标识拿去当槽位，所以要稳定。
 */
object CourseSessionExceptionApplier {

    /**
     * 这门课在 [date] **实际要上**的课时（按开始时间升序）
     *
     * @param exceptions 这门课相关的例外记录（不区分课程 —— 内部按 courseId 过滤）
     */
    fun resolve(
        course: Course,
        date: LocalDate,
        exceptions: List<CourseSessionException>,
    ): List<ResolvedCourseSession> {
        val mine = exceptions.filter { it.courseId == course.id }
        if (mine.isEmpty()) return regularSessions(course, date)

        // ===== 这门课「挪到」了这一天 =====
        //
        // ⚠️ Phase 31 2.5：**全量处理**，不是只认第一条。
        //
        // 数据库的唯一索引是 `(courseId, date)` —— 约束的是「一门课一天一条例外」，
        // **没有**约束「一个目标日期只能被挪来一节课」。
        // 于是完全可能有两天的课分别挪到同一天（周三那节和周四那节都挪到周五），
        // 改之前只认 `firstOrNull` → 第二节被**整节丢掉**，
        // 课表上凭空少一节课、日历上那天也少一节。
        //
        // 现在按 `filter` 全量处理：每条改期记录各产出一节，各带各的原定日期。
        val movedInSessions: List<ResolvedCourseSession> = mine.mapNotNull { ex ->
            if (ex.type != CourseSessionExceptionType.MOVED) return@mapNotNull null
            val target = ex.movedToDate ?: return@mapNotNull null
            if (SemesterDateResolver.toLocalDate(target) != date) return@mapNotNull null
            val sourceDate = SemesterDateResolver.toLocalDate(ex.date)
            // 锚 = 原日期那天**最早**的那个课时（sortOrder 要稳定，闹钟标识靠它）
            val anchor = sourceSessions(course, sourceDate).firstOrNull() ?: return@mapNotNull null
            ResolvedCourseSession(
                session = anchor,
                startTime = ex.movedStartTime ?: anchor.startTime,
                endTime = ex.movedEndTime ?: anchor.endTime,
                movedIn = true,
                sourceDate = sourceDate,
                // 把「这条挪来的课来自哪条例外记录」带出去 ——
                // 「取消这条例外」要的就是这个 id（Phase 31 3.1）。
                sourceExceptionId = ex.id,
            )
        }

        // ===== 这门课在这一天被停课 / 被挪走 → 那天不上 =====
        val dayMillis = SemesterDateResolver.toStartOfDayMillis(date)
        val suspendedHere = mine.any { it.date == dayMillis }

        // ⚠️ 「挪来的」和「这天本来就有课」是两件独立的事 —— 两边**并存**。
        // 高数每周一/三/五，把周三那节挪到周五 → 周五应该有两节（10:00 的 + 15:00 挪来的），
        // 而不是只剩一节。
        //
        // ⚠️ 同日改期（只改时间、不改日期）：例外挂在这一天 → `suspendedHere` 为真 →
        // 常规课被清掉，只留挪过去的那一节（否则同一格子里会出现两块）。
        val regular = if (suspendedHere) emptyList() else regularSessions(course, date)

        return (regular + movedInSessions).sortedBy { it.startTime }
    }

    /**
     * 这门课在 [date] **本来就有**的课时（不考虑例外）
     */
    private fun regularSessions(course: Course, date: LocalDate): List<ResolvedCourseSession> =
        course.effectiveSessions
            .filter { it.dayOfWeek == date.dayOfWeek.value }
            .sortedBy { it.sortOrder }
            .map { ResolvedCourseSession(it, it.startTime, it.endTime) }

    /**
     * 原日期那天的课时（改期挪走时用来取「锚」）
     */
    private fun sourceSessions(course: Course, sourceDate: LocalDate): List<CourseSession> =
        course.effectiveSessions
            .filter { it.dayOfWeek == sourceDate.dayOfWeek.value }
            .sortedBy { it.sortOrder }
}
