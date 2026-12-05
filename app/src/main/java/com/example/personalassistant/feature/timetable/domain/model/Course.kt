package com.example.personalassistant.feature.timetable.domain.model

/**
 * 课程领域模型
 *
 * 与 CourseEntity 不同：
 *   - 业务语义清晰，不含数据库注解
 *   - 提供 weeks 解析和冲突判断等业务方法
 *   - 与 UI 层之间通过 mapper 转换
 *
 * ## 一门课 = 课程本体 + 若干个课时（Phase 28）
 *
 * 改造前：一门课 = 一个上课时段（星期几 + 起止时间都长在课程身上）。
 * 改造后：**一门课 = 课程本体 + N 个 [CourseSession]**。
 * 例：高等数学每周一 1-2 节、周三 3-4 节、周五 5-6 节 —— 一门课，三个课时。
 *
 * @param id 数据库主键；新建时为 0
 * @param name 课程名称
 * @param teacher 教师
 * @param location 上课地点
 * @param dayOfWeek **主时段镜像**（= 第一个课时的星期几），1=周一，7=周日
 * @param startTime **主时段镜像**（= 第一个课时的开始时间，当天分钟数，0-1439）
 * @param endTime **主时段镜像**（= 第一个课时的结束时间，当天分钟数，0-1439，且 > startTime）
 * @param color ARGB 颜色值，对应调色板中的索引或自由色
 * @param semester 所属学期名称（与 SemesterEntity.name 对齐）；null 表示未指定
 * @param weeks 周次规则（null 表示全学期）
 * @param reminderMinutes 课前提醒分钟数；0 表示不提醒
 * @param note 备注
 * @param sessions 这门课的**全部课时**；空列表表示「还没建课时」
 * @param createdAt 创建时间戳
 * @param updatedAt 更新时间戳
 */
data class Course(
    val id: Long = 0L,
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val dayOfWeek: Int,
    val startTime: Int,
    val endTime: Int,
    val color: Int,
    val semester: String? = null,
    val weeks: String? = null,
    val reminderMinutes: Int = 15,
    val note: String? = null,
    /** 学分（Phase 12 新增；null = 未填） */
    val credit: Double? = null,
    /** 绩点（0.0 ~ 学校制式上限；Phase 12 新增，Phase 30 起随 GpaRule.scaleMax 浮动；null = 未填） */
    val gradePoint: Double? = null,
    /**
     * 这门课的**全部课时**（Phase 28 新增）
     *
     * 默认空列表 —— 这样现有所有构造 `Course(...)` 的地方（测试、日历、提醒）
     * 不用立刻改就能编译。空列表在语义上表示「这门课只有一个时段，
     * 就是主时段镜像」，由 [effectiveSessions] 兜底。
     */
    val sessions: List<CourseSession> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    init {
        require(name.isNotBlank()) { "课程名称不能为空" }
        require(dayOfWeek in 1..7) { "dayOfWeek 必须在 1..7" }
        require(startTime in 0..1439) { "startTime 必须在 0..1439" }
        require(endTime in 0..1439) { "endTime 必须在 0..1439" }
        require(endTime > startTime) { "endTime 必须大于 startTime" }
        require(reminderMinutes in 0..720) { "reminderMinutes 必须在 0..720" }
    }

    /**
     * **实际生效**的课时列表
     *
     * 渲染层永远至少看到一个课时：
     * - 有课时记录 → 就是它们
     * - 没有课时记录（老数据没播种 / 导入的旧备份）→ 用主时段镜像兜底出一个单课时
     *
     * ⚠️ 这条兜底很重要：一门课在课表上必须至少占一个格子，
     * 「没有课时」不能让整门课从课表上消失。
     *
     * Phase 28 P10：兜底出来的课时**带上课程级的教师 / 地点** ——
     * 它代表的本来就是「这门课的那个时段」，教师地点自然跟课程本体一致。
     */
    val effectiveSessions: List<CourseSession>
        get() = sessions.ifEmpty {
            listOf(
                CourseSession(
                    courseId = id,
                    dayOfWeek = dayOfWeek,
                    startTime = startTime,
                    endTime = endTime,
                    sortOrder = 0,
                    teacher = teacher,
                    location = location,
                ),
            )
        }

    /**
     * 当前课程是否在指定周次上课
     *
     * weeks 规则：
     *   - null / ""           全学期都上课
     *   - "1-16"              1 到 16 周都上课
     *   - "1,3,5"             第 1、3、5 周上课
     *   - "1-8,10-16"         1-8 周以及 10-16 周上课
     *
     * ## Phase 29：判定落到**课时**粒度
     *
     * 同一门课的不同上课时段可能不是每周都上 —— 课时的 `weeks` 优先，
     * 没有自己的周次才回落课程级的（见 [resolvedWeeks]）。
     *
     * 所以这里是「**任一课时**在这一周上课」就算整门课在这一周有课。
     *
     * 对**没有课时级周次**的老数据（课时的 weeks 全是 null），
     * 每个课时都回落成课程级的 weeks，判定结果与改造前**完全一致**。
     */
    fun appliesToWeek(weekNumber: Int): Boolean =
        effectiveSessions.any { session ->
            WeeksRule.appliesToWeek(
                weekNumber = weekNumber,
                rule = session.resolvedWeeks(weeks),
            )
        }

    /** **主时段**时长（分钟）—— 按主时段镜像算，不是所有课时之和 */
    val durationMinutes: Int get() = endTime - startTime

    /** 是否需要提醒 */
    val hasReminder: Boolean get() = reminderMinutes > 0

    companion object {
        /** 一天最多 1440 分钟 */
        const val MINUTES_PER_DAY = 1440
    }
}
