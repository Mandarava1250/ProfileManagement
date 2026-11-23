package com.example.personalassistant.feature.timetable.domain.model

/**
 * 课时例外 —— 某门课在**某一天**的临时安排（Phase 30 P6 调课 / 请假）
 *
 * 课表是「每周重复」的规则，例外是**某一天的偏离**：
 * - [CourseSessionExceptionType.SUSPENDED] 停课（那天不上）
 * - [CourseSessionExceptionType.MOVED] 改期（挪到别的日子 / 时间）
 *
 * ## 口径
 *
 * - [date]：原定日期（当天 00:00 的毫秒时间戳）
 * - [movedToDate]：改期后的新日期；停课时为 null
 * - [movedStartTime] / [movedEndTime]：改期后的时段（当天分钟数 0-1439）
 * - 一门课一天最多一条例外（数据库层用 `(courseId, date)` 唯一索引保证）
 */
data class CourseSessionException(
    val id: Long = 0L,
    val courseId: Long,
    val date: Long,
    val type: CourseSessionExceptionType,
    val movedToDate: Long? = null,
    val movedStartTime: Int? = null,
    val movedEndTime: Int? = null,
    val note: String? = null,
)

/**
 * 例外的两种类型
 *
 * ## 为什么用枚举而不是裸 Int
 *
 * 实体里存 Int（0/1），但业务代码里到处 `if (type == 0)` 是 bug 的温床 ——
 * 「0 到底是停课还是改期」读代码的人得翻回实体定义才敢确定。
 * 枚举让类型自己会说话。
 *
 * @param code 数据库里存的值（**不要改** —— 改了就跟老数据对不上了）
 */
enum class CourseSessionExceptionType(val code: Int) {
    /** 停课（请假 / 老师开会） */
    SUSPENDED(0),

    /** 改期（挪到别的日子 / 时间） */
    MOVED(1),
    ;

    companion object {
        /**
         * 从数据库的值还原类型。
         *
         * 遇到未知值时**退回 [SUSPENDED]**（当作停课）而不是抛异常 ——
         * 判成停课的后果是「那天少显示一节课」，判成改期的后果是
         * 「凭空多出一节课 + 可能指向一个不存在的日期」，后者更糟。
         */
        fun fromCode(code: Int): CourseSessionExceptionType =
            entries.firstOrNull { it.code == code } ?: SUSPENDED
    }
}
