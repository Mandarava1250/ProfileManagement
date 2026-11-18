package com.example.personalassistant.feature.timetable.domain.model

/**
 * 课时领域模型 —— 「一门课」下面的**一个上课时段**
 *
 * ## 它和 [Course] 的关系
 *
 * 改造前：一门课 = 一个上课时段（星期几 + 起止时间都长在课程身上）。
 * 改造后：**一门课 = 课程本体 + 若干个课时**。
 *
 * 举例：高等数学每周一 1-2 节、周三 3-4 节、周五 5-6 节 ——
 * 这是**一门**课（名字/老师/地点/颜色/学期/周次都一样），但有**三个**上课时段，
 * 每个时段有自己的星期几和起止时间。这三个时段就是三个 [CourseSession]。
 *
 * 与 [CourseSessionEntity] 不同：
 *   - 业务语义清晰，不含数据库注解
 *   - 提供区间相交判断（[overlaps]）等业务方法
 *   - 与 UI 层之间通过 mapper 转换
 *
 * ## 时间口径
 * - [dayOfWeek]：1=周一 … 7=周日（与 [Course] 同一套口径）
 * - [startTime] / [endTime]：当天分钟数（0-1439），与具体日期无关，避免时区干扰
 *
 * ## 教师 / 地点：课时级优先，空串回落课程级
 *
 * Phase 28 P10 起，「授课教师 / 上课地点」也下沉到课时：
 * - 同一门课不同周次可能换老师、换教室（分组实验、外教课）
 * - [teacher] / [location] = 这个课时**自己**的值；**空串 = 沿用课程级的默认**
 *
 * 落库口径：存**原始值**（空就存空），不在写库时把课程级的值烤进课时 ——
 * 否则用户后来改课程级教师，已经落库的课时就永远跟着旧值走。
 * 渲染时的回落由 [resolvedTeacher] / [resolvedLocation] 统一负责。
 *
 * @param id 数据库主键；新建时为 0
 * @param courseId 所属课程 id（[Course.id]）；新建时为 0
 * @param dayOfWeek 星期几，1=周一，7=周日
 * @param startTime 开始时间（当天分钟数，0-1439）
 * @param endTime 结束时间（当天分钟数，0-1439，且 > startTime）
 * @param sortOrder 课程内的显示顺序（0 起）；同一门课的课时按它排序
 * @param teacher 这个课时自己的授课教师；空串 = 沿用 [Course.teacher]
 * @param location 这个课时自己的上课地点；空串 = 沿用 [Course.location]
 * @param weeks 这个课时自己的周次规则；**null = 沿用 [Course.weeks]**（Phase 29）
 */
data class CourseSession(
    val id: Long = 0L,
    val courseId: Long = 0L,
    val dayOfWeek: Int,
    val startTime: Int,
    val endTime: Int,
    val sortOrder: Int = 0,
    /** 这个课时自己的授课教师；空串 = 沿用课程级 */
    val teacher: String = "",
    /** 这个课时自己的上课地点；空串 = 沿用课程级 */
    val location: String = "",
    /**
     * 这个课时自己的周次规则；**null = 沿用课程级**（Phase 29）
     *
     * 规则串格式跟 [Course.weeks] 一致（`"1-16"` / `"1,3,5"` / `"1-8,10-16"`）。
     */
    val weeks: String? = null,
) {
    init {
        require(dayOfWeek in 1..7) { "dayOfWeek 必须在 1..7" }
        require(startTime in 0..1439) { "startTime 必须在 0..1439" }
        require(endTime in 0..1439) { "endTime 必须在 0..1439" }
        require(endTime > startTime) { "endTime 必须大于 startTime" }
    }

    /** 课时时长（分钟） */
    val durationMinutes: Int get() = endTime - startTime

    /**
     * 与另一课时是否在同一天且时间区间相交
     *
     * - 同一天（dayOfWeek 相同）
     * - 时间区间有交集：startA < endB && endA > startB
     *   （首尾相接不算相交 —— 08:00-09:40 与 09:40-11:00 可以连排）
     *
     * ⚠️ 这里**不含**「是不是同一门课」的判断 —— 同一门课的两个课时互相撞了也是错，
     * 但那属于「课程内部自相矛盾」，由上层单独报（见方案里的冲突检测）。
     */
    fun overlaps(other: CourseSession): Boolean =
        dayOfWeek == other.dayOfWeek && startTime < other.endTime && endTime > other.startTime

    companion object {
        /** 一天最多 1440 分钟 */
        const val MINUTES_PER_DAY = 1440
    }
}

/**
 * 「课时自己的值优先，空的回落课程级」—— **唯一**的实现处
 *
 * 渲染层（课表格子 / 时间线 / 日程流 / 提醒通知）和编辑页都走这里。
 * 两处各写一遍 `ifBlank` 的话，早晚有一处忘了回落，
 * 用户就会看到「有的地方显示张三，有的地方空白」。
 *
 * @param own 课时自己的值
 * @param courseLevel 课程级的默认值
 */
fun resolveSessionMeta(own: String, courseLevel: String): String = own.ifBlank { courseLevel }

/**
 * 这个课时的**授课教师**（空 → 回落课程级）
 *
 * @param courseTeacher 课程级的教师（课时的值为空时用它）
 */
fun CourseSession.resolvedTeacher(courseTeacher: String): String = resolveSessionMeta(teacher, courseTeacher)

/**
 * 这个课时的**上课地点**（空 → 回落课程级）
 *
 * 口径同 [resolvedTeacher]。
 *
 * @param courseLocation 课程级的地点（课时的值为空时用它）
 */
fun CourseSession.resolvedLocation(courseLocation: String): String = resolveSessionMeta(location, courseLocation)

/**
 * 这个课时的**周次规则**（null → 回落课程级）
 *
 * Phase 29：周次也下沉到课时了 —— 同一门课的不同上课时段可能不是每周都上
 * （比如「高数」每周一连上 16 周，但「实验课」只在单周上）。
 *
 * 口径跟 [resolvedTeacher] / [resolvedLocation] 一致：**课时自己的值优先，空的回落课程级**。
 *
 * ⚠️ 这里用 **null** 而不是空串表示「没单独设置」——
 * 跟教师 / 地点用空串不同，是因为周次在迁移时**刻意没回填**（见 [com.example.personalassistant.core.database.Migration_21_22]）：
 * 存量课时全是 NULL，直接就是「沿用课程级」，不需要一条 UPDATE 去抄。
 *
 * @param courseWeeks 课程级的周次规则（课时的值为 null 时用它）
 */
fun CourseSession.resolvedWeeks(courseWeeks: String?): String? = weeks ?: courseWeeks
