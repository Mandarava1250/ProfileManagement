package com.example.personalassistant.feature.calendar.domain.model

import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule

/**
 * Phase 7c：日历事件（Domain 模型）
 *
 * 与 [com.example.personalassistant.feature.calendar.data.local.EventEntity] 一一对应，
 * 但去掉了 Room 注解 + 默认值简化，业务语义更清晰。
 *
 * - [date] 当天 00:00 时间戳（用作月视图分组键，与一天内的具体时刻无关）
 * - [isAllDay] = true 时忽略 [startTime] / [endTime]（整天事件）
 * - [startTime] / [endTime] 毫秒时间戳（含具体小时分钟），用于在日/周视图精确定位
 * - [reminder] 提前多少分钟提醒；null 表示不提醒
 * - [linkedTaskId] 关联任务（可选，UI 点击跳到任务详情）
 *
 * 设计取舍：
 * - [color] 用 Int 存 ARGB，UI 层用 Color(color) 还原
 * - [category] 留 String 字段（先用自由文本，未来 Phase 8 扩展为分类管理）
 * - Phase 8 Sub-step 9：[categoryId] 关联到 event_categories 表；[category] 旧字段保留只读兼容
 */
data class Event(
    val id: Long = 0L,
    val title: String,
    val date: Long,
    val isAllDay: Boolean = false,
    val startTime: Long? = null,
    val endTime: Long? = null,
    val color: Int = DEFAULT_COLOR,
    val reminder: Int? = null,
    val note: String? = null,
    /**
     * 分类 ID（Phase 8 Sub-step 9）
     *
     * - null → 无分类（默认）
     * - 旧字段 [category] 保留只读兼容
     */
    val categoryId: Long? = null,
    val category: String? = null,
    val linkedTaskId: Long? = null,
    /**
     * Phase 30 P6.4：这个事件是**从课程生成的**时的课程 id
     *
     * - null → 不是课程生成的事件（用户手建的）
     * - 非 null → 「课程 → 日历事件」一键生成的，幂等键的一部分
     *
     * ⚠️ **不建外键** —— 跟 [linkedTaskId] 同一口径：删了课程，日历上已经排好的事件留着，
     * 用户看到的是「这节课」，不至于凭空消失。
     */
    val linkedCourseId: Long? = null,
    /**
     * Phase 30 P6.4：这一节课的**原定时刻**
     *
     * = 原定日期当天 00:00 的毫秒 + 该课时的开始分钟数
     *
     * ⚠️ **为什么不是「原定日期」而是「原定时刻」**：
     * 一门课同一天可能有**两个课时**（周一 8:00 与 10:00）。
     * 如果幂等键只用 `(courseId, 原定日期)`，这两节会撞成同一个键 ——
     * 第二次生成时其中一节就被当成「已存在」跳过，那节课永远出不来。
     * 把开始分钟数编进去，键才是 `(课程, 这一次课)` 粒度 ✅
     *
     * ⚠️ 改期之后，事件落在**新日期**上（[date] 是新日期），但这里记的仍是**原定时刻**。
     * 用原定时刻才能保证「同一门课的同一次课」只生成一个事件（无论它被挪到哪天）。
     */
    val linkedCourseDate: Long? = null,
    /**
     * Phase 8 Sub-step 9 Step 3：RRULE 重复规则
     *
     * - null → 不重复（单次事件）
     * - 非 null → 首次发生日期是 [date]，后续 occurrence 由 [com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceExpander] 按规则展开
     *
     * 涟宝设计取舍：
     * - DB 存的是 RFC 5545 字符串（[rrule]）；domain 层用 [RecurrenceRule] 对象（强类型）
     * - mapper 层做 toString ↔ RecurrenceRule 互转
     */
    val recurrence: RecurrenceRule? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /**
     * 锚点日期（DTSTART）—— 重复事件**第一次发生**的那天
     *
     * - 非重复事件 → 与 [date] 相同（默认取值）
     * - 重复事件的**虚拟 occurrence** → 原事件的锚点日期（occurrence 自己的 [date] 是它发生的那天）
     *
     * ## 为什么需要它
     *
     * 虚拟 occurrence 是查询时现算出来的，它的 [date] 是 **occurrence 日期**，
     * 而 DB 里那一行的 `date` 是**锚点日期**。
     * 直接把 occurrence 当成「原事件」编辑并保存 → DB 的锚点被覆盖成 occurrence 日期 →
     * 整条序列从那天重新起算，之前几次凭空消失、之后整体平移。
     *
     * 所以「编辑 occurrence」必须拿得到锚点 —— 就是这个字段。
     * 默认值取 [date]，所以非重复事件（以及所有直接 `Event(date = ...)` 的老代码）不用改。
     */
    val anchorDate: Long = date,
) {
    init {
        require(title.isNotBlank()) { "事件标题不能为空" }
        require(reminder == null || reminder >= 0) { "reminder 不能为负数" }
    }

    /**
     * 全天事件：[isAllDay] = true，或显式没有 startTime/endTime
     */
    val isEffectivelyAllDay: Boolean get() = isAllDay || (startTime == null && endTime == null)

    /** 是否有具体的起止时间（用于在日/周视图渲染为时间块） */
    val hasTimeRange: Boolean get() = !isEffectivelyAllDay && startTime != null && endTime != null

    companion object {
        /** 默认色：Material 3 primary（与 EventEntity 默认对齐） */
        const val DEFAULT_COLOR: Int = 0xFF6750A4.toInt()
    }
}