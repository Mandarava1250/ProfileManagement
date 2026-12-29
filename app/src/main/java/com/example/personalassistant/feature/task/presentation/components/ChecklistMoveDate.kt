package com.example.personalassistant.feature.task.presentation.components

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 把已有截止时间挪到目标日期，并保留原来的时分秒。
 *
 * 没有截止时间时沿用“只选日期”的旧口径，落在目标日末尾；
 * 对已经带时间的事项，不能因为点了“今天”就悄悄改成 23:59:59。
 */
internal fun moveDueDateTo(
    dueDate: Long?,
    targetDate: LocalDate,
    zone: ZoneId,
): Long {
    val time = dueDate
        ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        ?: END_OF_DAY
    return targetDate.atTime(time).atZone(zone).toInstant().toEpochMilli()
}

internal fun dueDateIsOn(
    dueDate: Long?,
    targetDate: LocalDate,
    zone: ZoneId,
): Boolean = dueDate != null &&
    Instant.ofEpochMilli(dueDate).atZone(zone).toLocalDate() == targetDate

private val END_OF_DAY: LocalTime = LocalTime.of(23, 59, 59, 999_000_000)
