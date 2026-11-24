package com.example.personalassistant.feature.calendar.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * 日历事件实体
 *
 * - date: 当天 00:00 时间戳（用做日历分组键）
 * - isAllDay=true 时忽略 startTime/endTime
 * - reminder: 提前多少分钟提醒
 */
@Entity(
    tableName = "events",
    indices = [
        Index("date"),
        Index(value = ["date", "startTime"]),
        // Phase 30 P6：「课程 → 日历事件」的幂等键 —— 按 (课程, 这一节课的**原定时刻**) 查重
        // （不是「那一天」—— 同一天两节课要能各占一个键，靠的就是时刻里的分钟数）
        Index(value = ["linkedCourseId", "linkedCourseDate"])
    ]
)
@Serializable
data class EventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "title")
    val title: String,

    /** 当天 00:00 时间戳（用作日历月视图分组）*/
    @ColumnInfo(name = "date")
    val date: Long,

    /**
     * 关联分类 ID（Phase 8 Sub-step 9 新增）
     *
     * - null 表示未分类
     * - 外键 reference：event_categories.id（ON DELETE SET NULL）
     * - 旧字段 [category] 保留只读兼容（sub-step 9 之前的数据迁移用，后续可弃用）
     */
    @ColumnInfo(name = "categoryId", index = true)
    val categoryId: Long? = null,

    @ColumnInfo(name = "isAllDay")
    val isAllDay: Boolean = false,

    /** 开始时间（毫秒时间戳）*/
    @ColumnInfo(name = "startTime")
    val startTime: Long? = null,

    /** 结束时间（毫秒时间戳）*/
    @ColumnInfo(name = "endTime")
    val endTime: Long? = null,

    /** ARGB 颜色 */
    @ColumnInfo(name = "color")
    val color: Int = 0xFF6750A4.toInt(),

    /** 提前多少分钟提醒 */
    @ColumnInfo(name = "reminder")
    val reminder: Int? = null,

    @ColumnInfo(name = "note")
    val note: String? = null,

    /** 用户分类：「会议」「生日」「纪念日」等 */
    @ColumnInfo(name = "category")
    val category: String? = null,

    /** 关联的任务 ID（可选，日历里点事件跳到任务详情）*/
    @ColumnInfo(name = "linkedTaskId")
    val linkedTaskId: Long? = null,

    /**
     * Phase 30 P6：这个事件是从哪门课**生成**出来的（`courses.id`）
     *
     * ## 为什么需要它
     *
     * 「课程 → 日历事件一键生成」必须**幂等** —— 用户点第二次不能生成出一堆重复事件。
     * 幂等键就是 `(linkedCourseId, linkedCourseDate)`：
     * 「这门课的这一次课，已经生成过事件了没有」。
     * （[linkedCourseDate] 里含课时的开始分钟数 —— 同一天的两节课不会撞键）
     *
     * ## ⚠️ 弱引用，**不建外键**
     *
     * 跟 [linkedTaskId] 同一个待遇：删课之后事件应该留下
     * （课没了，但那天确实有课这件事不该消失），所以这里不加外键约束。
     *
     * ⚠️ 可空列**不写** `defaultValue` —— 迁移里那一列也不带 `DEFAULT`，
     * 两侧天然一致（Room 2.6 的列比对是**双向**的）。
     */
    @ColumnInfo(name = "linkedCourseId")
    val linkedCourseId: Long? = null,

    /**
     * Phase 30 P6：这个事件对应课程的**哪一次课**（原定时刻）
     *
     * = 原定日期当天 00:00 的毫秒 + 该课时的开始分钟数
     *
     * 与 [linkedCourseId] 一起构成幂等键。
     *
     * ⚠️ **为什么带开始分钟数而不是只存日期**：一门课同一天可能有两个课时
     * （周一 8:00 与 10:00）。只存日期的话两节会撞成同一个键，
     * 第二次生成时其中一节被当成「已存在」跳过 —— 那节课永远出不来。
     *
     * ⚠️ 改期后事件落在新日期上，但 [linkedCourseDate] 记的仍是**原定时刻** ——
     * 否则改期会让同一个键消失，下次生成就会多出一份。
     */
    @ColumnInfo(name = "linkedCourseDate")
    val linkedCourseDate: Long? = null,

    /**
     * Phase 8 Sub-step 9 Step 3：RRULE 重复规则（RFC 5545 字符串）
     *
     * - null → 不重复（单次事件）
     * - 非 null → 存的是 RRULE 序列化字符串（如 "FREQ=WEEKLY;BYDAY=MO,WE"）
     * - 首次发生日期用 [date] 字段，展开逻辑由 [com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceExpander] 处理
     */
    @ColumnInfo(name = "rrule")
    val rrule: String? = null,

    @ColumnInfo(name = "createdAt")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updatedAt")
    val updatedAt: Long = System.currentTimeMillis()
)
