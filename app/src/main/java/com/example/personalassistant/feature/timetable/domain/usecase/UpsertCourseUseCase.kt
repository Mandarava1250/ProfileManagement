package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseConflict
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.InternalSessionOverlap
import com.example.personalassistant.feature.timetable.domain.model.SessionConflict
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.util.SessionConflictMatcher
import javax.inject.Inject

/**
 * 新增或更新课程
 *
 * ## Phase 28：逐课时冲突检测
 *
 * 流程：
 *  1. **同门课内部重叠检查** —— 本门课的两个课时自己撞了（见下方说明）
 *  2. **逐课时跨课程冲突检查** —— 遍历 `course.sessions`，任一课时撞了别的课就记一条
 *  3. 若 force = false 且存在任何冲突，抛出异常，由上层决定是否提示
 *  4. 整门课一次性写入（`upsertCourseWithSessions`：课程 + 课时 + 三列镜像，一个事务）
 *  5. 返回 CourseConflict 以便上层展示提示
 *
 * ## ⚠️ 为什么同门课内部重叠要单独查
 *
 * Repository 的冲突检测会把「被编辑课程自己」整个排除掉
 * （不排除的话，改时间时旧值会跟自己撞）。
 * 代价是：**同一门课的两个课时互相重叠**这类冲突查不出来 ——
 * 只能在这里自己查（对 `course.sessions` 两两比 [CourseSession.overlaps]）。
 *
 * ## Phase 31 2.5：周次口径
 *
 * - 冲突检测除了「时间撞不撞」，还要看**周次有没有公共部分**：
 *   「1-8 周」和「9-16 周」一次都不会同时上 → 不算冲突。
 * - 判定统一走 [SessionConflictMatcher] —— Repository 与这里共用同一份判定，
 *   不会出现「Repository 说撞了、这里却找不到撞的课时」。
 * - 冲突明细里带上**公共周次**（[SessionConflict.conflictingWeeks]），
 *   UI 才能告诉用户「第 1-8 周冲突」。
 *
 * @param force true = 忽略冲突强制写入；false = 有冲突则抛 CourseConflictException
 * @param weekNumber **收窄到哪一周**；null = 「任意一周撞上都算」（= 规则级相交）。
 *
 *   ⚠️ 保存课程时**默认传 null**，而且这是刻意的：
 *   一门课是**整个学期**生效的 ——「1-16 周」的课在第 9 周也要上。
 *   按某一周收窄的话，「这周不撞、别的周撞」的冲突会被**漏掉**，
 *   用户存进去以后真的撞了却没人提醒过他。
 *
 *   宁可多报一次（用户可以在冲突框里选「仍然保存」），也不要漏报。
 *   命中的具体周次由 [SessionConflict.conflictingWeeks] 给出（「第 9-16 周」）。
 *
 *   只有**确实只关心单周**的调用方才传具体周号。
 */
class UpsertCourseUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    suspend operator fun invoke(
        course: Course,
        force: Boolean = false,
        weekNumber: Int? = null,
    ): CourseConflict {
        // 没有课时记录时，用主时段镜像兜底出一个单课时 —— 语义上「这门课只有一个时段」
        val sessions = course.effectiveSessions

        // ===== 1. 同门课内部课时重叠 =====
        val internalOverlaps = findInternalOverlaps(course, sessions)

        // ===== 2. 逐课时跨课程冲突 =====
        val details = mutableListOf<SessionConflict>()
        val conflictsById = linkedMapOf<Long, Course>()
        sessions.forEach { session ->
            // 这一节的周次规则：课时自己的优先，没有就回落课程级
            val sessionWeeks = session.resolvedWeeks(course.weeks)
            repository.findSessionConflicts(
                semester = course.semester,
                session = session,
                excludeCourseId = course.id,
                sessionWeeks = sessionWeeks,
                weekNumber = weekNumber,
            ).forEach { other ->
                conflictsById[other.id] = other
                // 找出「到底是对方的哪个课时撞的」+「撞在哪些周」
                val match = SessionConflictMatcher.findMatch(
                    session = session,
                    sessionWeeks = sessionWeeks,
                    theirCourse = other,
                    weekNumber = weekNumber,
                )
                val theirSession = match?.theirSession
                    ?: other.effectiveSessions.firstOrNull { it.overlaps(session) }
                    ?: other.effectiveSessions.first()
                details += SessionConflict(
                    session = session,
                    conflictingCourse = other,
                    conflictingSession = theirSession,
                    conflictingWeeks = match?.weeks,
                )
            }
        }

        val conflicts = conflictsById.values.toList()
        if (!force && (conflicts.isNotEmpty() || internalOverlaps.isNotEmpty())) {
            throw CourseConflictException(
                CourseConflict(
                    newCourse = course,
                    conflicts = conflicts,
                    sessionDetails = details,
                    internalOverlaps = internalOverlaps,
                ),
            )
        }

        // ===== 3. 整门课一次性写入 =====
        val stamped = course.copy(updatedAt = System.currentTimeMillis())
        repository.upsertCourseWithSessions(stamped)
        return CourseConflict(stamped, emptyList())
    }

    /**
     * 找出课时列表内部互相重叠的组合
     *
     * 两两比较（i < j），每一对只记一次。
     */
    private fun findInternalOverlaps(
        course: Course,
        sessions: List<CourseSession>,
    ): List<InternalSessionOverlap> {
        if (sessions.size < 2) return emptyList()
        val result = mutableListOf<InternalSessionOverlap>()
        for (i in sessions.indices) {
            for (j in i + 1 until sessions.size) {
                val weeksOverlap = WeeksRule.overlap(
                    sessions[i].resolvedWeeks(course.weeks),
                    sessions[j].resolvedWeeks(course.weeks),
                )
                if (sessions[i].overlaps(sessions[j]) && weeksOverlap.isConflicting) {
                    result += InternalSessionOverlap(sessions[i], sessions[j])
                }
            }
        }
        return result
    }
}

/**
 * 课程冲突异常：上层捕获后可弹出"是否继续"对话框
 *
 * 消息里带上了冲突数量（跨课程门数 + 内部重叠对数）。
 */
class CourseConflictException(val conflict: CourseConflict) : Exception(
    buildString {
        append("课程与 ${conflict.conflicts.size} 门已有课程时间冲突")
        if (conflict.internalOverlaps.isNotEmpty()) {
            append("，且本课程内部有 ${conflict.internalOverlaps.size} 处课时重叠")
        }
    },
)
