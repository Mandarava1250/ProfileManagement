package com.example.personalassistant.feature.me.domain.usecase

import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.usecase.CourseRecordStatistics
import javax.inject.Inject

/**
 * 计算 GPA
 *
 * ## 公式
 * `GPA = Σ(credit × gradePoint) / Σ(credit)`
 *
 * ## 排除规则
 * - **当前学期**的课不参与计算（在修还没出分，混进来会把均分拉低）
 * - `credit` 为 `null`（未填）的课不参与
 * - `gradePoint` 为 `null`（未填）的课不参与
 * - `gradePoint` 越界（< 0 或 > 规则的 `scaleMax`）的课不参与
 * - `credit` ≤ 0 的课不参与
 *
 * ## 上限从哪来
 *
 * **上限必须跟用户学校的制式走，不能写死 4.0。**
 * 5.0 制的学校录一门 4.5 绩点的课，写死 4.0 会让这门课直接消失 —— 成绩明明填了，
 * GPA 却算不出来。规则里的 `scaleMax` 就是这条上限的唯一真相源，
 * 落库侧（课程编辑页）与计算侧（本类）必须用同一把尺子。
 *
 * ## Phase 30：成绩记录**优先**，没有才回落 `courses`
 *
 * 有了 `course_records` 之后，一门课的成绩以「最新那条记录」为准。
 * 但**不能只认记录** —— 老用户（以及导入老备份的用户）可能整门课都没有记录，
 * 那时必须回落到 `courses.gradePoint` / `courses.credit`。
 *
 * ⚠️ **这条回落是硬要求**：不回落的话，老用户装上新版 GPA 直接变 0，
 * 那是能把用户吓到的回归。「这门课有没有记录」由 [recordsByCourse] 决定，
 * 没传这个参数（默认空 Map）时行为与改造前**完全一致**。
 *
 * ## 边界
 * - 没有任何课贡献有效数据时返回 `null`（UI 显示"暂无成绩"）
 * - 至少一门课有效才返回计算结果
 *
 * ## 入参
 * @param courses 用户所有课（不限学期）；内部按 `excludedSemester` 过滤
 * @param excludedSemester 要排除的学期名（通常传当前学期 `Semester.isCurrent` 的那个）；
 *        `null` 表示"不按学期排除"（如学期为空的早期用户）
 * @param rule 学校绩点规则（决定绩点合法区间）；默认 4.0 制
 * @param recordsByCourse 成绩记录（courseId → 该课的全部记录）；
 *        **某门课有记录时用记录（取最新那条），没有才回落到 `courses`**。
 *        默认空 Map = 全部走 `courses`（改造前的行为）
 *
 * ## 为什么是 `open`
 *
 * 项目约定「Fake 优先、不引 mockk / mockito」——
 * 「我」页的 ViewModel 测试要验证「`recordsByCourse` 真的传进来了」，
 * 就得能**看见**这次调用的入参。
 * 把类与 [invoke] 标成 `open`，测试就能继承它、记下入参再调 `super` ——
 * 零 mock 依赖，也不用把纯函数拆成接口（那会把 Hilt 绑定图也搅进来）。
 */
open class CalculateGpaUseCase @Inject constructor() {

    open operator fun invoke(
        courses: List<Course>,
        excludedSemester: String?,
        rule: GpaRule = GpaRule.DEFAULT,
        recordsByCourse: Map<Long, List<CourseRecord>> = emptyMap(),
    ): GpaSummary? {
        val eligible = eligibleContributions(courses, excludedSemester, rule, recordsByCourse)

        if (eligible.isEmpty()) return null

        val totalCredits: Double = eligible.sumOf { it.first }
        if (totalCredits == 0.0) return null

        val weightedSum: Double = eligible.sumOf { it.first * it.second }
        val gpa = weightedSum / totalCredits

        return GpaSummary(
            gpa = gpa,
            totalCredits = totalCredits,
            courseCount = eligible.size,
        )
    }

    /**
     * 每门课参与 GPA 计算的 (学分, 绩点) 二元组
     *
     * Phase 32 G2：抽成公共函数是为了让**GPA 与加权统计用同一份课集**。
     *
     * 以前两边各写一套：GPA 用「有记录优先 + 没记录回落到课程自己的绩点」，
     * 加权统计只用「有记录的课」—— 同一屏上两个数来自**不同课集**，
     * 学生核对不上。
     *
     * 现在这里是唯一真相源：两边都调它，口径不会再漂移。
     *
     * ⚠️ 它是**成员函数**而不是 companion 的静态方法 ——
     * [toEligiblePair] 是成员扩展函数，在 companion object 里调用时**没有隐式的分派接收者**，会报
     * 「Unresolved reference」。放在类体里才有 `this`。
     *
     * @param courses 全部课程
     * @param excludedSemester 要排除的学期（在修的课还没出分）；null = 不排除
     * @param rule 绩点换算规则（记录侧的绩点按它**实时换算**）
     * @param recordsByCourse courseId → 该课的全部成绩记录
     * @return 参与计算的 (学分, 绩点) 列表（不满足条件的课已被过滤）
     */
    fun eligibleContributions(
        courses: List<Course>,
        excludedSemester: String?,
        rule: GpaRule,
        recordsByCourse: Map<Long, List<CourseRecord>>,
    ): List<Pair<Double, Double>> = courses.asSequence()
        .filter { course -> excludedSemester == null || course.semester != excludedSemester }
        .mapNotNull { it.toEligiblePair(rule, recordsByCourse) }
        .toList()

    /**
     * 把课程转成可纳入计算的 (credit, gradePoint) 二元组
     *
     * **有成绩记录时以记录为准**（取 `recordedAt` 最新的那条），
     * 没有记录才回落到 `courses` 自己的 `credit` / `gradePoint`。
     *
     * 不满足下列任一条件返回 `null`：
     *  - credit 不为 null 且 > 0
     *  - gradePoint 落在规则允许的区间内（`[0, rule.scaleMax]`）
     *
     * ## 记录侧的绩点是**实时换算**的
     *
     * 记录表里没有绩点列，绩点由 `score` 按**当前**规则换算 ——
     * 用户改了学校制式，成绩立刻按新制式重算。
     */
    private fun Course.toEligiblePair(
        rule: GpaRule,
        recordsByCourse: Map<Long, List<CourseRecord>>,
    ): Pair<Double, Double>? {
        val record = recordsByCourse[id]
            ?.let { CourseRecordStatistics.currentRecord(it) }
        if (record != null) {
            val recordCredit = record.credit
            if (recordCredit <= 0.0) return null
            val recordGradePoint = rule.scoreToGradePoint(record.score)
            if (!rule.isGradePointInRange(recordGradePoint)) return null
            return recordCredit to recordGradePoint
        }

        // 回落：这门课没有成绩记录 → 用 courses 自己的成绩（改造前的行为）
        val c = credit ?: return null
        val g = gradePoint ?: return null
        if (c <= 0.0) return null
        if (!rule.isGradePointInRange(g)) return null
        return c to g
    }

    companion object {
        /**
         * 4.0 制的绩点上限（默认规则的 `scaleMax`）
         *
         * 仅作文档与兜底用 —— 真正的判定走 `GpaRule.isGradePointInRange`，
         * 让 5.0 制 / 4.3 制的学校能录进自己的绩点。
         */
        const val MAX_GRADE_POINT = 4.0
    }
}

/**
 * GPA 汇总结果
 *
 * @param gpa 加权 GPA（已乘 Σcredit / Σcredit）
 * @param totalCredits 参与计算的总学分
 * @param courseCount 参与计算的课程数
 */
data class GpaSummary(
    val gpa: Double,
    val totalCredits: Double,
    val courseCount: Int,
)
