package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord

/**
 * 成绩记录的**统计计算**（加权平均分 / 加权绩点 / 初学 vs 现有）
 *
 * ## 为什么是**纯函数**而不是 usecase 类
 *
 * 这些计算**没有 IO、没有协程、没有依赖注入** —— 输入一批记录，输出一个数。
 * 做成纯函数的好处：
 * - JVM 单测直接调，不需要 Room / Hilt / 协程环境；
 * - UI、ViewModel、仓储层想要哪个口径都能调，**不会各写一遍公式**；
 * - 公式只有一处，改口径不会漏改某个调用点。
 *
 * ## 为什么住在 `feature/timetable/domain/usecase`
 *
 * 计算的输入是 [CourseRecord]（`feature/timetable` 的领域模型），
 * 而 [GpaRule] 住在 `core/academic`。
 * - 放 `core/academic` → `core` 就要反向依赖 `feature/timetable`，**方向反了**（硬规矩）。
 * - 放 `feature/me` → `feature/timetable` 就得反向依赖 `feature/me`，
 *   而 `feature/me` 已经依赖 `feature/timetable`（`CalculateGpaUseCase` 用 `Course`），
 *   那是**成环**。
 * - 放 `feature/timetable/domain/usecase` → `timetable → core` 向下依赖，
 *   `me → timetable` 向下依赖，**两个方向都不成环**。✓
 */
object CourseRecordStatistics {

    // ===== 加权统计 =====

    /**
     * 加权平均分 = `Σ(score × credit) / Σ(credit)`
     *
     * @param records 参与统计的记录
     * @return 加权平均分；**学分总和为 0 时返回 `null`**
     *
     * ## 为什么是 `null` 而不是 0
     *
     * 「平均分 0 分」和「**没有数据**」是两件完全不同的事：
     * 前者说明用户考砸了，后者说明压根没录成绩。
     * 返回 0 会让 UI 显示「平均分 0.0」，用户以为自己是 0 分 —— 那是**误导**。
     *
     * 空列表也走这条路（学分总和 = 0 → `null`）。
     *
     * ## ⚠️ 本函数**不做过滤**
     *
     * 公式就是字面意思：给多少条就算多少条。
     * 想按「学分 > 0」过滤，用 [eligibleForWeighted]。
     */
    fun weightedAverageScore(records: List<CourseRecord>): Double? {
        val totalCredits = records.sumOf { it.credit }
        if (totalCredits == 0.0) return null
        val weightedSum = records.sumOf { it.score * it.credit }
        return weightedSum / totalCredits
    }

    /**
     * 加权绩点 = `Σ(gradePoint(score, 当前 rule) × credit) / Σ(credit)`
     *
     * @param records 参与统计的记录
     * @param rule 学校绩点规则（**当前**的）；默认 4.0 制
     * @return 加权绩点；学分总和为 0 时返回 `null`（理由同 [weightedAverageScore]）
     *
     * ## 绩点是**实时换算**的
     *
     * 这里调的是 `rule.scoreToGradePoint(score)` —— 不读库里存的绩点快照
     * （表里根本没有那一列）。
     * 所以同一批记录在 4.0 制与 5.0 制下算出**不同的**加权绩点：
     * 用户改学校制式，历史成绩立刻按新制式重算 —— 这正是 [GpaRule] 的既定语义。
     */
    fun weightedGradePoint(
        records: List<CourseRecord>,
        rule: GpaRule = GpaRule.DEFAULT,
    ): Double? {
        val totalCredits = records.sumOf { it.credit }
        if (totalCredits == 0.0) return null
        val weightedSum = records.sumOf { rule.scoreToGradePoint(it.score) * it.credit }
        return weightedSum / totalCredits
    }

    /**
     * 挑出「参与加权统计」的记录（学分 > 0）
     *
     * 与 `courses` 侧的既有口径一致（学分 ≤ 0 的课不参与 GPA 计算）。
     * 加权函数本身**不调**它 —— 过滤口径交给调用方决定，避免「悄悄少算几条」。
     */
    fun eligibleForWeighted(records: List<CourseRecord>): List<CourseRecord> =
        records.filter { it.credit > 0.0 }

    // ===== 单条记录的挑选 =====

    /**
     * 「现有成绩」= `recordedAt` **最新**的那条
     *
     * `recordedAt` 完全相同时取 **id 更大**的那条（后插入的算「更新」）。
     */
    fun currentRecord(records: List<CourseRecord>): CourseRecord? =
        records.minWithOrNull(
            compareByDescending<CourseRecord> { it.recordedAt }.thenByDescending { it.id },
        )

    /**
     * 「初学成绩」= `type == INITIAL` 里 `recordedAt` **最早**的那条
     *
     * **没有 INITIAL 记录时**，退回到「全部记录里最早的那条」——
     * 总得有个「起点」才能对比，退回而不是返回 `null`。
     *
     * `recordedAt` 完全相同时取 **id 更小**的那条（先插入的算「更早」）。
     */
    fun initialRecord(records: List<CourseRecord>): CourseRecord? {
        if (records.isEmpty()) return null
        val initialCandidates = records.filter { it.type == CourseRecordType.INITIAL }
        val pool = initialCandidates.ifEmpty { records }
        return pool.minWithOrNull(
            compareBy<CourseRecord> { it.recordedAt }.thenBy { it.id },
        )
    }

    /**
     * 每门课取「现有成绩」（最新的一条）
     *
     * @return courseId → 该课最新的一条记录
     *
     * ## 为什么要先「每门课取一条」
     *
     * 一门课可能有多条记录（期初 / 期中 / 期末 / 补考）。
     * 全都丢进加权平均里 = **同一门课被重复计权**（4 学分的课算了两遍）——
     * 算出来的「平均分」根本不是平均分。
     * 所以做**全校 / 全学期**统计时，必须先按课取「现有成绩」。
     */
    fun currentRecordsByCourse(records: List<CourseRecord>): Map<Long, CourseRecord> =
        records.groupBy { it.courseId }
            .mapValues { (_, group) -> requireNotNull(currentRecord(group)) { "分组不可能为空" } }

    // ===== 初学 vs 现有 =====

    /**
     * 「初学成绩 vs 现有成绩」的对比
     *
     * @param records **同一门课**的成绩记录
     * @param rule 学校绩点规则（绩点差按**当前**规则实时换算）
     * @return 对比结果；没有记录时返回 `null`
     *
     * ## 输出什么
     * - [CourseRecordComparison.initial] / [CourseRecordComparison.current]：两条具体记录
     * - [CourseRecordComparison.scoreDiff]：分数差（现有 − 初学）
     * - [CourseRecordComparison.gradePointDiff]：绩点差（现有 − 初学）
     *
     * 只有一条记录时，初学 = 现有，两个差都是 0 —— 这不是「没有对比」，
     * 而是「这门课只考过一次，进退步为 0」。
     */
    fun compareInitialAndCurrent(
        records: List<CourseRecord>,
        rule: GpaRule = GpaRule.DEFAULT,
    ): CourseRecordComparison? {
        val initial = initialRecord(records) ?: return null
        val current = currentRecord(records) ?: return null
        val initialGradePoint = rule.scoreToGradePoint(initial.score)
        val currentGradePoint = rule.scoreToGradePoint(current.score)
        return CourseRecordComparison(
            initial = initial,
            current = current,
            initialGradePoint = initialGradePoint,
            currentGradePoint = currentGradePoint,
            scoreDiff = current.score - initial.score,
            gradePointDiff = currentGradePoint - initialGradePoint,
        )
    }
}

/**
 * 「初学 vs 现有」的对比结果
 *
 * @param initial 初学成绩（`INITIAL` 里最早的那条；没有 INITIAL 时是全部记录里最早的那条）
 * @param current 现有成绩（`recordedAt` 最新的那条）
 * @param initialGradePoint 初学绩点（按**当前**规则实时换算）
 * @param currentGradePoint 现有绩点（按**当前**规则实时换算）
 * @param scoreDiff 分数差 = 现有分数 − 初学分数（正数 = 有进步）
 * @param gradePointDiff 绩点差 = 现有绩点 − 初学绩点（正数 = 有进步）
 */
data class CourseRecordComparison(
    val initial: CourseRecord,
    val current: CourseRecord,
    val initialGradePoint: Double,
    val currentGradePoint: Double,
    val scoreDiff: Double,
    val gradePointDiff: Double,
)
