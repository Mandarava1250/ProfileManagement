package com.example.personalassistant.feature.calendar.data

import com.example.personalassistant.feature.calendar.domain.usecase.GenerateCourseEventsUseCase
import com.example.personalassistant.feature.timetable.domain.CourseEventGenerationResult
import com.example.personalassistant.feature.timetable.domain.CourseEventGenerator
import com.example.personalassistant.feature.timetable.domain.model.Semester
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 30 P6.4：课表侧端口 [CourseEventGenerator] 的**日历侧实现**
 *
 * ## 它在哪、为什么在这
 *
 * 端口定义在**使用方**（课表），实现放在**提供方**（日历）——
 * 于是依赖方向永远是 calendar → timetable，跟项目里已有的方向一致。
 * 课表侧只看见接口，看不见这个类。
 *
 * ## 它做什么
 *
 * 1. 把「学期名」变成真正的 [Semester]（决定展开出来的周次范围与日期边界）
 * 2. 取出该学期的**全部课程（含课时）**与**全部课时例外**（停课 / 改期）
 * 3. 交给 [GenerateCourseEventsUseCase] —— 展开、写库、幂等去重都在那儿
 * 4. 把日历侧的结果翻译成端口口径的计数
 *
 * ⚠️ 这一步「翻译」是端口的代价：日历侧有自己的结果类型（带 `Event` 语义），
 * 课表侧有自己的结果类型（只有计数）。两个类型长得像，但**不能合并** ——
 * 合并就等于把日历的类型漏进课表，端口就白设了。
 */
@Singleton
class CalendarCourseEventGenerator @Inject constructor(
    private val timetableRepository: TimetableRepository,
    private val generateCourseEvents: GenerateCourseEventsUseCase,
) : CourseEventGenerator {

    override suspend fun generate(
        semester: String?,
        overwrite: Boolean,
    ): CourseEventGenerationResult {
        // ① 定下是哪个学期
        //
        // ⚠️ 指定了学期名却查不到它 → **直接返回空**，不回落去当前学期。
        // 悄悄换一个学期去生成，用户看到的是「这个学期的课出现在日历上了」，
        // 但他点的明明是另一个学期 —— 这种错比不生成糟得多。
        val target = resolveSemester(semester) ?: return CourseEventGenerationResult()

        // ② 该学期的全部课程（**含课时**）+ 全部例外（停课 / 改期）
        //
        // 用 first() 取一次快照就够 —— 这是个「生成」动作，不是持续订阅。
        val courses = timetableRepository.observeCoursesWithSessions(target.name).first()
        val exceptions = timetableRepository.observeCourseSessionExceptions().first()

        // ③ 真正的活儿在 UseCase 里：展开 → 转事件 → 幂等去重 → 写库
        val result = generateCourseEvents(courses, target, exceptions, overwrite)

        // ④ 翻译成端口口径
        return CourseEventGenerationResult(
            created = result.created,
            skipped = result.skipped,
            overwritten = result.deleted,
        )
    }

    /**
     * 学期名 → 学期
     *
     * @param name 学期名；null = 当前学期
     * @return 查不到时返回 null（调用方据此**什么都不做**）
     */
    private suspend fun resolveSemester(name: String?): Semester? =
        if (name != null) {
            timetableRepository.getSemesterByName(name)
        } else {
            timetableRepository.observeCurrentSemester().first()
        }
}
