package com.example.personalassistant.feature.calendar.data.mapper

import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule

/**
 * Phase 7c：EventEntity ↔ Event 双向映射
 *
 * - toDomain：DB 读出后立刻转 domain，避免 UI/UseCase 看到 Entity
 * - toEntity：DB 写入前转 Entity（自动同步 updatedAt）
 *
 * 设计取舍：Mapper 只做字段对应，不做业务校验（id > 0、date 合法等校验由 UseCase 层处理）。
 */

internal fun EventEntity.toDomain(): Event = Event(
    id = id,
    title = title,
    date = date,
    isAllDay = isAllDay,
    startTime = startTime,
    endTime = endTime,
    color = color,
    reminder = reminder,
    note = note,
    // Phase 8 Sub-step 9：categoryId 优先；旧 category 字段保留（只读兼容）
    categoryId = categoryId,
    category = category,
    linkedTaskId = linkedTaskId,
    // Phase 30 P6.4：课程事件的幂等键（linkedCourseDate 记的是**原定时刻**，含开始分钟数）
    linkedCourseId = linkedCourseId,
    linkedCourseDate = linkedCourseDate,
    // Phase 8 Sub-step 9 Step 3：rrule（RFC 5545 字符串）→ RecurrenceRule（强类型）
    recurrence = rrule?.let { RecurrenceRule.fromRfcString(it) },
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun Event.toEntity(): EventEntity = EventEntity(
    id = id,
    title = title,
    date = date,
    isAllDay = isAllDay,
    startTime = startTime,
    endTime = endTime,
    color = color,
    reminder = reminder,
    note = note,
    // Phase 8 Sub-step 9：保存时只写 categoryId；旧 category 字段保留（只读兼容）
    categoryId = categoryId,
    category = category,
    linkedTaskId = linkedTaskId,
    // Phase 30 P6.4：课程事件的幂等键（linkedCourseDate 记的是**原定时刻**，含开始分钟数）
    linkedCourseId = linkedCourseId,
    linkedCourseDate = linkedCourseDate,
    // Phase 8 Sub-step 9 Step 3：RecurrenceRule → rrule（RFC 5545 字符串），null 时存 null
    rrule = recurrence?.toRfcString(),
    createdAt = createdAt,
    updatedAt = System.currentTimeMillis(),
)