package com.example.personalassistant.core.academic

import kotlinx.serialization.Serializable

/**
 * 一条「百分制分数段 → 绩点」的映射
 *
 * 设计要点：
 *  - 列表按 minScore 降序排（高分区优先匹配）
 *  - 任何 minScore ≤ X 的分数匹配第一个 minScore ≤ X 的条目
 *  - 没有匹配的项，按 [GpaRule.scaleMin] 兜底
 *  - 默认值见 [GpaRule.DEFAULT_GRADING_SCALE]
 */
@Serializable
data class GradeMapping(
    /** 分数段下限（含）。0~100 */
    val minScore: Int,
    /** 该段对应的绩点，0 ~ scaleMax */
    val gradePoint: Double,
) {
    init {
        require(minScore in 0..100) { "minScore 必须在 0..100，实际 $minScore" }
        require(gradePoint >= 0.0) { "gradePoint 不能为负，实际 $gradePoint" }
    }
}

/**
 * GPA 计算规则（学校定制）
 *
 * 默认 4.0 制：
 *  - [scaleMax] = 4.0
 *  - [scaleMin] = 0.0
 *  - [gradingScale] = 4 档（90/4.0, 80/3.0, 70/2.0, 60/1.0，<60 兜底 scaleMin）
 *
 * 自定义学校（如 5.0 制 / 4.3 制）只需替换三个字段，旧成绩按新规则重新计算。
 *
 * ## 为什么住在 `core/academic` 而不是 `feature/me`
 *
 * 这条规则有两个消费方：
 *  - 「我」模块的 GPA 区块 / 绩点反推（`feature/me`）
 *  - 课表的课程编辑页 —— 百分制分数自动换算绩点（`feature/timetable`）
 *
 * 而 `feature/me` 的 GPA 计算（`CalculateGpaUseCase`）本来就依赖 `feature/timetable` 的
 * `Course` 模型 —— 也就是**依赖方向已经是 me → timetable**。若让课表反过来引用
 * `feature/me` 里的规则，就会形成 me ⇄ timetable 的环，Kotlin 编译期能过但架构上说不通。
 *
 * README 的开发规范写着「跨模块复用下沉到 `core/`」—— 这就是那条规则的归宿：
 * 两个 feature 都能向下依赖 `core`，谁也不必认识谁。
 */
@Serializable
data class GpaRule(
    /** 学校最高绩点（满分绩点）。中国/美国 4.0、加拿大 4.3、英国某些 5.0 */
    val scaleMax: Double = 4.0,
    /** 学校最低绩点（不及格线对应的绩点），通常 0.0。少数学校 P/F 课算 1.0 */
    val scaleMin: Double = 0.0,
    /** 百分制分数段 → 绩点。空时按 [DEFAULT_GRADING_SCALE] 兜底 */
    val gradingScale: List<GradeMapping> = DEFAULT_GRADING_SCALE,
) {
    init {
        require(scaleMax > 0.0) { "scaleMax 必须 > 0" }
        require(scaleMin in 0.0..scaleMax) { "scaleMin 必须在 [0, scaleMax]=$scaleMax，实际 $scaleMin" }
    }

    /**
     * 把百分制分数翻成绩点
     *
     * 规则：gradingScale 按 minScore 降序后，第一个 minScore ≤ score 的就是结果；
     * 没有匹配（score 低于最低档）时返回 [scaleMin]。
     */
    fun scoreToGradePoint(score: Int): Double {
        val sorted = gradingScale.sortedByDescending { it.minScore }
        return sorted.firstOrNull { score >= it.minScore }?.gradePoint ?: scaleMin
    }

    /**
     * 把百分制分数翻成绩点（分数**可以是小数**）
     *
     * ## 为什么需要这个重载
     *
     * `course_records.score` 存的是 `Double`（百分制分数，允许 89.5 这种小数），
     * 而 [scoreToGradePoint] 只收 `Int`。调用方若自己写 `roundToInt()` 就会出错：
     * **89.5 四舍五入成 90 → 4.0 绩点**，而按分数段语义 89.5 落在「80 段」→ 3.0。
     * 一分之差就是 1.0 绩点的差距，不能靠四舍五入。
     *
     * ## 与 Int 版**完全等价**
     *
     * 分数段的下界（[GradeMapping.minScore]）都是整数，所以
     * 「`score >= 段下界`」在两个版本里判定的是**同一批分数**：
     * - `89.9`：Int 版取 89（落在 80 段）；Double 版 89.9 ≥ 80 且 < 90（同样落在 80 段）✓
     * - `90.0`：Int 版 90 ≥ 90（落在 90 段）；Double 版同理 ✓
     *
     * 换句话说，Double 版**不截断、不四舍五入**，只是把「落在哪一段」这件事
     * 做得更精确。
     */
    fun scoreToGradePoint(score: Double): Double {
        val sorted = gradingScale.sortedByDescending { it.minScore }
        return sorted.firstOrNull { score >= it.minScore }?.gradePoint ?: scaleMin
    }

    /**
     * 把绩点翻成最近的百分制分数下界（用于反查 UI 显示）
     *
     * 多个分数段映射到同一个绩点时取其中最高的 minScore（最贴近该绩点的分数）。
     * 找不到对应段返回 `null`。
     */
    fun gradePointToMinScore(gradePoint: Double): Int? =
        gradingScale.filter { it.gradePoint == gradePoint }.maxByOrNull { it.minScore }?.minScore

    /**
     * 绩点是否在当前规则允许的区间内
     *
     * 落库与计算两边都用它判合法 —— 5.0 制的学校绩点 4.5 是合法的，
     * 写死 4.0 上限会让这类成绩直接消失。
     *
     * 下界取 `0.0` 而**不是** [scaleMin]：scaleMin 的含义是「不及格兜底绩点」
     * （[scoreToGradePoint] 在分数低于最低档时返回它），不是「绩点区间下界」。
     * 若把下界绑到 scaleMin，P/F 课算 1.0 的学校录「0 分」绩点会被判非法 —— 成绩直接丢了。
     */
    fun isGradePointInRange(gradePoint: Double): Boolean =
        gradePoint in 0.0..scaleMax

    companion object {
        /** 中国通用 4.0 制默认转换表 */
        val DEFAULT_GRADING_SCALE: List<GradeMapping> = listOf(
            GradeMapping(90, 4.0),
            GradeMapping(80, 3.0),
            GradeMapping(70, 2.0),
            GradeMapping(60, 1.0),
        )

        val DEFAULT = GpaRule()
    }
}
