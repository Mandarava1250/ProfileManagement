package com.example.personalassistant.feature.timetable.domain.model

import com.example.personalassistant.core.academic.CourseRecordType

/**
 * 成绩记录领域模型 —— 「一门课」的**一次**成绩
 *
 * ## 为什么要有这张表（而不是继续用 `courses.gradePoint`）
 *
 * 改造前：一门课 = 一个成绩（`courses.gradePoint` 一个数字）。
 * 改造后：一门课 = **N 条成绩记录**（期初 / 期中 / 期末 / 补考），各有各的分数、日期与学分快照。
 *
 * 「初学成绩 vs 现有成绩」的对比就建立在这上面：
 * 初学 = `type == INITIAL` 的那条，现有 = `recordedAt` 最新那条。
 *
 * ## 为什么**不存绩点**
 *
 * 表里只有百分制 `score`，**没有 `gradePoint` 列** —— 绩点由 `score` 按**当前**的
 * [com.example.personalassistant.core.academic.GpaRule] 实时换算。
 *
 * 理由是 [GpaRule] 的既有语义：「改制式后旧成绩按新规则重新计算」。
 * 存一份绩点快照，就等于给每条成绩钉死一个「当时的规则」——
 * 用户把学校制式从 4.0 改成 4.3 之后，老成绩还钉在 4.0 制上算出来的绩点上，
 * 那条语义当场就打架了。实时换算则天然满足它。
 *
 * @param id 数据库主键；新建时为 0
 * @param courseId 所属课程 id（→ `courses.id`，删课连带删记录）
 * @param semester 学期名（**快照**：课可能后来被删 / 改学期，记录要留得住自己的归属）
 * @param score 百分制分数，0~100
 * @param credit **这条记录当时的学分快照**
 * @param type 记录类型；`null` = 库里存的是无法识别的类型字符串（见 [CourseRecordType.fromStorage]）
 * @param recordedAt 记录时间（排序、「初学 vs 现有」的对比都靠它）
 * @param note 备注
 */
data class CourseRecord(
    val id: Long = 0L,
    val courseId: Long,
    val semester: String,
    val score: Double,
    val credit: Double,
    val type: CourseRecordType?,
    val recordedAt: Long,
    val note: String? = null,
) {
    init {
        require(score in 0.0..100.0) { "score 必须在 0..100，实际 $score" }
        // ⚠️ 这里**只能**挡非有限值（NaN / Infinity），**不能**挡负学分。
        // 负学分是合法的领域数据 —— CourseRecordStatistics.eligibleForWeighted
        // 就是靠「学分 > 0」把它筛掉的（补考、重修的场景会出现负学分记录）。
        // 在 init 里 require(credit >= 0) 会让那些记录**根本构造不出来**。
        require(credit.isFinite()) { "credit 必须是有限值，实际 $credit" }
    }
}
