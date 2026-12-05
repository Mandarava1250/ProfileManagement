package com.example.personalassistant.feature.calendar.presentation

import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule

/**
 * Phase 7c Sub-step 5：事件编辑状态（Compose 表单状态）
 *
 * ## 设计动机
 * - 直接用 [Event] 做表单状态会有 4 个问题：
 *   1. date 是当天 00:00 时间戳，UI 选择日期后需要重算（容易忘）
 *   2. startTime/endTime 是 epoch ms，UI 需要每次都做 zone 转换
 *   3. 没有"未填"概念（null 表示未填，但不能区分"已填但为 0"）
 *   4. createdAt / updatedAt / id 在编辑过程中不应该变化
 * - 所以单独建模一个表单状态，提交时再 map 回 [Event]
 *
 * ## 字段语义
 * - [originalId]：编辑已有事件时为该事件的 id；新增时为 0
 * - [date]：**表单上显示 / 编辑的那一天**（当天 00:00 时间戳，必填）
 *   - 新建 → 用户选的那天
 *   - 编辑原事件本身 → 事件的日期
 *   - 编辑某个 **occurrence**（重复事件展开出来的那一次）→ **occurrence 日期**
 * - [anchorDate]：**写回 DB 的日期**（= 重复事件的锚点 / 首次发生日）
 *   - 表单显示用 [date]，落库用 [anchorDate] —— 两者分开是 Bug 1 的修复：
 *     把 occurrence 当成原事件保存，会把锚点改成 occurrence 日期，
 *     整条序列从那天重新起算（之前的几次消失、之后整体平移）。
 *   - 默认值 = [date]，所以非 occurrence 的场景（新建 / 编辑原事件）行为不变。
 * - [startHour] / [startMinute]：开始时间（null = 未填，代表无具体时刻/全天事件）
 * - [endHour] / [endMinute]：结束时间（null = 未填）
 * - [isAllDay]：是否全天（true 时忽略 startHour/startMinute/endHour/endMinute，UI 隐藏时间选择器）
 * - [hasTime]：是否有具体起止时间（false 时 isAllDay 永远 true）
 * - [reminderMinutes]：null = 不提醒；否则提前多少分钟提醒
 * - [originalEvent]：打开编辑器时的**原始 Event 快照**（null = 新建）
 *   - 保存时用它取消「旧 occurrence 闹钟」—— 旧的重复规则 / 旧锚点只存在于这份快照里
 *     （表单状态只有当前值，改完就看不出旧规则是什么了）。
 *
 * ## 提交时 map 规则
 * - 若 hasTime && isAllDay=false → 把 hour:minute 拼到 date 上得到 epoch ms
 * - 若 hasTime=false → startTime=null, endTime=null（自动全天）
 * - 若 reminderMinutes=null → reminder=null
 *
 * 设计取舍：颜色/分类默认值由 UI 层决定，不在这里硬编码。
 */
data class EventEditState(
    val originalId: Long = 0L,
    val title: String = "",
    /** 表单显示 / 编辑的那一天（当天 00:00 时间戳）。见 KDoc「字段语义」。 */
    val date: Long = 0L,
    /**
     * 写回 DB 的日期（锚点 / 首次发生日）。
     *
     * 默认 = [date]（新建、编辑原事件时两者相同）；只有编辑 occurrence 时才不同。
     */
    val anchorDate: Long = date,
    val isAllDay: Boolean = true,
    val hasTime: Boolean = false,
    val startHour: Int? = null,
    val startMinute: Int? = null,
    val endHour: Int? = null,
    val endMinute: Int? = null,
    /**
     * Phase 8 Sub-step 9：分类 ID（替代旧 category String）
     *
     * - null → 无分类
     * - 保存时同时写 categoryId，旧 [category] 字段保留（只读兼容，可空）
     */
    val categoryId: Long? = null,
    val category: String = "",
    val note: String = "",
    val reminderMinutes: Int? = null,
    val color: Int = Event.DEFAULT_COLOR,
    val linkedTaskId: Long? = null,
    /**
     * Phase 8 Sub-step 9 Step 3：RRULE 重复规则（编辑状态）
     *
     * - null → 不重复
     * - 非 null → 提交时 toRfcString() 写入 DB 的 [Event.rrule]
     */
    val recurrence: RecurrenceRule? = null,
    /**
     * 打开编辑器时的**原始 Event 快照**（null = 新建）
     *
     * 存在的唯一理由：保存时要取消「旧的 occurrence 闹钟」，
     * 而旧的重复规则 / 旧锚点只存在于这份快照里（表单状态里只有**改完之后**的值）。
     */
    val originalEvent: Event? = null,
) {
    /** 当前是否为「新建」模式（originalId == 0） */
    val isNew: Boolean get() = originalId == 0L

    /**
     * 把表单状态还原为 [Event]
     *
     * 调用方负责补 createdAt / updatedAt：
     * - 新建：交给 repository 默认值（System.currentTimeMillis）
     * - 更新：保留原 Event 的 createdAt
     *
     * 时间字段转换：
     * - hasTime=false → startTime=null, endTime=null, isAllDay=true
     * - hasTime=true && isAllDay=false → 计算 epoch ms
     * - hasTime=true && isAllDay=true → 忽略 hour/minute，存 null
     *
     * ## ⚠️ 写回的是 [anchorDate]，不是 [date]
     *
     * 编辑 occurrence 时 [date] 是 occurrence 日期、[anchorDate] 才是锚点。
     * 落库必须用锚点 —— 否则整条重复序列会从 occurrence 那一天重新起算。
     * 时刻（hour:minute）取自 occurrence，但 occurrence 的时刻-of-day 与锚点相同
     * （展开时按锚点的时刻搬到 occurrence 那天），所以拼到锚点日期上是对的。
     */
    fun toEvent(
        createdAt: Long,
        updatedAt: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Event = buildEvent(createdAt, updatedAt, zone, anchorDate)

    /**
     * 还原成 [Event]，但 [Event.date] 用 [date]（**表单显示的那一天**）
     *
     * 给「实时冲突检测」用 —— 冲突要按**用户正在看的那天**判，
     * 而不是锚点那天（编辑 occurrence 时两者不同）。
     *
     * ⚠️ **不要**拿它去落库：落库必须用 [toEvent]（写回锚点）。
     */
    fun toEventForDisplay(
        createdAt: Long,
        updatedAt: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Event = buildEvent(createdAt, updatedAt, zone, date)

    /**
     * 真正干活的映射：[baseDate] 决定事件落在哪一天。
     *
     * - [toEvent] 传锚点日期 → 落库用
     * - [toEventForDisplay] 传 occurrence 日期 → 冲突检测用
     *
     * ⚠️ 时刻（hour:minute）**跟着 baseDate 一起搬** ——
     * 只改 date 不改 startTime 会留下一行「日期是锚点、时刻却是 occurrence 那天」的时间戳，
     * 展开 occurrence 时又会按它取时刻-of-day，很容易错位。
     */
    private fun buildEvent(
        createdAt: Long,
        updatedAt: Long,
        zone: java.time.ZoneId,
        baseDate: Long,
    ): Event {
        val finalIsAllDay = isAllDay || !hasTime
        val startMillis: Long?
        val endMillis: Long?
        if (hasTime && !isAllDay &&
            startHour != null && startMinute != null &&
            endHour != null && endMinute != null
        ) {
            val startLocal = java.time.LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(baseDate), zone,
            )
                .withHour(startHour)
                .withMinute(startMinute)
                .withSecond(0)
                .withNano(0)
            val endLocal = java.time.LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(baseDate), zone,
            )
                .withHour(endHour)
                .withMinute(endMinute)
                .withSecond(0)
                .withNano(0)
            startMillis = startLocal.atZone(zone).toInstant().toEpochMilli()
            endMillis = endLocal.atZone(zone).toInstant().toEpochMilli()
        } else {
            startMillis = null
            endMillis = null
        }
        return Event(
            id = originalId,
            title = title.trim(),
            date = baseDate,
            isAllDay = finalIsAllDay,
            startTime = startMillis,
            endTime = endMillis,
            color = color,
            reminder = reminderMinutes,
            note = note.ifBlank { null },
            // Phase 8 Sub-step 9：保存 categoryId，旧 category 字符串保留（只读兼容）
            categoryId = categoryId,
            category = category.ifBlank { null },
            linkedTaskId = linkedTaskId,
            // Phase 8 Sub-step 9 Step 3：表单 recurrence → Event.recurrence
            recurrence = recurrence,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    companion object {
        /**
         * 从已有 [Event] 构建编辑状态（编辑模式入口）
         *
         * - date 沿用（表单显示用；occurrence 的话就是 occurrence 日期）
         * - anchorDate 取 [Event.anchorDate]（**落库用**，重复事件写回锚点而不是 occurrence 日期）
         * - originalEvent 存下原始快照（保存时用来取消旧的 occurrence 闹钟）
         * - 若有 startTime/endTime，转换为本地的 hour/minute
         * - hasTime 根据 isEffectivelyAllDay 推断
         */
        fun fromEvent(event: Event, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): EventEditState {
            val effective = event.isEffectivelyAllDay
            val start: java.time.LocalDateTime? = event.startTime?.let {
                java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zone)
            }
            val end: java.time.LocalDateTime? = event.endTime?.let {
                java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), zone)
            }
            return EventEditState(
                originalId = event.id,
                title = event.title,
                date = event.date,
                // ⚠️ 锚点 ≠ occurrence 日期时，两者必须分开（Bug 1）
                anchorDate = event.anchorDate,
                isAllDay = event.isAllDay,
                hasTime = !effective,
                startHour = start?.hour,
                startMinute = start?.minute,
                endHour = end?.hour,
                endMinute = end?.minute,
                // Phase 8 Sub-step 9：categoryId 优先；旧 category 字符串作为后备
                categoryId = event.categoryId,
                category = event.category.orEmpty(),
                reminderMinutes = event.reminder,
                color = event.color,
                linkedTaskId = event.linkedTaskId,
                // Phase 8 Sub-step 9 Step 3：回填 recurrence（rrule 已通过 mapper 转好）
                recurrence = event.recurrence,
                // 旧规则 / 旧锚点的快照 —— 保存时用来取消旧的 occurrence 闹钟（Bug 2）
                originalEvent = event,
            )
        }

        /**
         * 新建模式入口：给定日期（当天 00:00 时间戳）+ 默认时长
         */
        fun newOnDate(
            date: Long,
            startHour: Int = 9,
            startMinute: Int = 0,
            endHour: Int = 10,
            endMinute: Int = 0,
        ): EventEditState = EventEditState(
            originalId = 0L,
            title = "",
            date = date,
            isAllDay = false,
            hasTime = true,
            startHour = startHour,
            startMinute = startMinute,
            endHour = endHour,
            endMinute = endMinute,
        )
    }
}
