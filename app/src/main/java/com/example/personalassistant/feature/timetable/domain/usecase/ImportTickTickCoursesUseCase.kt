package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.core.ui.theme.CoursePalette
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.ticktick.TickTickCourseDraft
import javax.inject.Inject

/**
 * 把滴答清单解析出来的课程**草稿**写进课表
 *
 * ## 为什么逐门写
 *
 * 冲突检测是**逐门**做的（[UpsertCourseUseCase] 一次只处理一门课），
 * 所以这里也一门一门写：写完一门再写下一门。
 *
 * 这样做的直接好处是「中途撞了」不会留下半截数据 ——
 * 已经写进去的那几门是完整的，剩下没写的用户可以补选后继续导。
 *
 * ## 字段落位：周次写在**课时**上
 *
 * 滴答清单里一门课只有一条重复规则（同一批星期 + 同一批时间），
 * 但本项目 Phase 29 之后「周次」是**课时级**字段（[CourseSession.weeks]）。
 * 所以：
 * - 课程级 [Course.weeks] = null（不写）
 * - 每个课时写上这门课的周次规则（空串 → null = 沿用课程级 = 全学期）
 *
 * ## 教师 / 地点写在**课程级**
 *
 * 课时的 teacher / location 留**空串** = 沿用课程级
 * （见 [com.example.personalassistant.feature.timetable.domain.model.resolvedTeacher]）。
 * 不把课程级的值烤进课时 —— 烤进去的话，用户以后改了课程级教师，
 * 已经导入的课时就永远跟着旧值走了。
 */
class ImportTickTickCoursesUseCase @Inject constructor(
    private val upsertCourseUseCase: UpsertCourseUseCase,
) {
    /**
     * 把草稿写进课表
     *
     * @param drafts 要导入的课程草稿（**逐门**写入）
     * @param semester 导入到哪个学期；null = 不指定学期（课程落在「未归学期」）
     * @param force true = 忽略时间冲突硬写（用户点了「仍然导入」）
     * @param colorOffset 调色板起始下标 —— 连续导入时往后排，别整屏同色
     *
     * @return 实际写进去几门课、几个课时
     *
     * @throws CourseConflictException 有时间冲突且 [force] = false 时抛出。
     *   这里**故意不吞掉** —— 上层要靠它弹「仍然导入」确认框。
     */
    suspend operator fun invoke(
        drafts: List<TickTickCourseDraft>,
        semester: String?,
        force: Boolean = false,
        colorOffset: Int = 0,
    ): TickTickImportResult {
        var courseCount = 0
        var sessionCount = 0
        var skippedCount = 0

        drafts.forEachIndexed { index, draft ->
            val sessions = draft.sessions.mapIndexed { sessionIndex, session ->
                CourseSession(
                    dayOfWeek = session.dayOfWeek,
                    startTime = session.startMinutes,
                    endTime = session.endMinutes,
                    sortOrder = sessionIndex,
                    // 教师 / 地点留空串 = 沿用课程级（见类注释）
                    teacher = "",
                    location = "",
                    // 周次落在课时上；空串 → null = 沿用课程级（= 全学期）
                    weeks = draft.weeks.ifBlank { null },
                )
            }

            if (sessions.isEmpty()) {
                // 没有课时 = 在课表上占不了格子，跳过。
                // 正常流程下解析器不会产出这种草稿（认不出上课时间的任务早就被跳过了），
                // 这里只是兜底，免得 [Course] 的构造校验直接抛异常把整批导入带崩。
                skippedCount++
                return@forEachIndexed
            }

            val first = sessions.first()
            val course = Course(
                name = draft.title,
                teacher = draft.teacher,
                location = draft.location,
                // 三列镜像 = 第一个课时（老数据 / 旧备份没有课时记录时靠它兜底）
                dayOfWeek = first.dayOfWeek,
                startTime = first.startTime,
                endTime = first.endTime,
                color = colorAt(colorOffset + index),
                semester = semester,
                // 课程级周次留空 —— 周次在课时上
                weeks = null,
                reminderMinutes = DEFAULT_REMINDER_MINUTES,
                note = draft.note.ifBlank { null },
                sessions = sessions,
            )

            // 写入走 UpsertCourseUseCase —— 冲突检测、课时落库、镜像回写都在里面
            upsertCourseUseCase(course, force = force)

            courseCount++
            sessionCount += sessions.size
        }

        return TickTickImportResult(
            courseCount = courseCount,
            sessionCount = sessionCount,
            skippedCount = skippedCount,
        )
    }

    companion object {
        /**
         * 默认课前提醒（分钟）
         *
         * 跟手动新增课程一个口径（[Course.reminderMinutes] 默认值）——
         * 导入的课不该比手动的课更「不上心」。
         */
        const val DEFAULT_REMINDER_MINUTES = 15

        /**
         * 取调色板里的第 [index] 个颜色（ARGB）
         *
         * 负下标也兜住 —— 调用方传的颜色起点可能是负数，
         * 直接 `%` 会得到负下标然后崩在 [List.get] 上。
         */
        private fun colorAt(index: Int): Int {
            val size = CoursePalette.size
            val safe = ((index % size) + size) % size
            return CoursePalette[safe].value.toInt()
        }
    }
}

/**
 * 导入结果
 *
 * @param courseCount 写进去几门课
 * @param sessionCount 写进去几个课时
 * @param skippedCount 因为没有可用课时而跳过的草稿数（正常情况下是 0）
 */
data class TickTickImportResult(
    val courseCount: Int,
    val sessionCount: Int,
    val skippedCount: Int = 0,
)
