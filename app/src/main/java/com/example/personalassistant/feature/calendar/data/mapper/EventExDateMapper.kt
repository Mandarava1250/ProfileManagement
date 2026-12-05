package com.example.personalassistant.feature.calendar.data.mapper

import com.example.personalassistant.feature.calendar.data.local.EventExDateEntity
import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule

/**
 * Phase 31：把 `events.rrule` 里的 EXDATE 段还原成 `event_exdates` 表的行。
 *
 * ## 为什么需要它
 *
 * 排除日（EXDATE）在库里存了**两份**：
 *
 * - `event_exdates` 表 = 权威存储（可查询、可按事件批量读写）；
 * - `events.rrule` 字符串的 `EXDATE=` 段 = **备份载体**。
 *
 * 备份链路**不带** `event_exdates` 表 —— 排除日跟着 `events.rrule` 走
 * （见 `BackupFormatVersion` v7 的说明：「备份里靠 rrule 字符串携带，导入端解析后回填」）。
 *
 * 所以导入端必须能把 rrule 里的 EXDATE **解析回表**，
 * 否则表里就只剩导入前的残留行（孤儿），或者干脆是空的。
 *
 * ## 为什么用 `id = 0L`
 *
 * `event_exdates.id` 是自增主键，回填时用 `0L` 让 SQLite 自己分配 ——
 * 与 `CalendarRepositoryImpl.saveEventExDates` 的写法一致。
 */
object EventExDateMapper {

    /**
     * 从一批事件的 rrule 字符串解析出排除日行。
     *
     * - rrule 为 null / 解析失败 → 该事件没有排除日；
     * - EXDATE 段缺失 → 空集；
     * - 同一个 (eventId, exDate) 只出一行（表上有唯一索引，重复插入会报错）。
     */
    fun fromRruleStrings(events: List<EventEntity>): List<EventExDateEntity> {
        val rows = LinkedHashMap<Pair<Long, Long>, EventExDateEntity>()
        for (event in events) {
            val rrule = event.rrule ?: continue
            val rule = RecurrenceRule.fromRfcString(rrule) ?: continue
            for (day in rule.exDates) {
                val epochDay = day.toEpochDay()
                val key = event.id to epochDay
                if (rows.containsKey(key)) continue
                rows[key] = EventExDateEntity(
                    id = 0L,
                    eventId = event.id,
                    exDate = epochDay,
                )
            }
        }
        return rows.values.toList()
    }
}
