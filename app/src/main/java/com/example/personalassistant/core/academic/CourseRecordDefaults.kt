package com.example.personalassistant.core.academic

/**
 * 成绩记录的默认取值（迁移与领域层共用）
 *
 * ## 为什么这些「魔数」要有一处真相源
 *
 * `UNKNOWN_SEMESTER` 是 v23 迁移写进 `course_records.semester` 的**占位学期名**：
 * 老的 `courses.semester` 允许为 `null`（这门课没归任何学期），
 * 而 `course_records.semester` 是 `NOT NULL`（成绩记录总得有个归属），
 * 所以迁移时必须给 `null` 学期填一个明确的占位值。
 *
 * 迁移文件（`core/database`）与领域层（`feature/timetable`）都要认识这个值：
 * 迁移要写它，UI / 统计将来要读它。两边各写一个字面量，早晚有一处改了另一处没改 ——
 * 结果是「老用户迁过来的记录学期显示成一片空白」。
 *
 * 所以它住在 `core/academic`：**core → core** 与 **feature → core** 都是合法的依赖方向。
 */
object CourseRecordDefaults {

    /**
     * 课程没归学期时，成绩记录里填的占位学期名
     *
     * 之所以**不选空串**：空串在别处（`teacher` / `location`）已经被征用为
     * 「沿用上一级」的语义，再占用会撞车。
     * 之所以**不选 `null`**：`course_records.semester` 是 `NOT NULL` 列。
     */
    const val UNKNOWN_SEMESTER: String = "未指定学期"
}
