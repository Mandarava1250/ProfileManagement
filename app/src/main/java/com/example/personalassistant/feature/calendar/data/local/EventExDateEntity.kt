package com.example.personalassistant.feature.calendar.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Phase 31：重复事件的**排除日**（EXDATE，RFC 5545 §3.8.5.3）
 *
 * ## 为什么要有这张表
 *
 * 「每周三的例会，但国庆那周不参加」——这类需求以前无处安放：
 * RRULE 里没有 EXDATE，事件一旦存下去就只会「一直重复」。
 *
 * - 一行 = 一个「这个事件在这一天不发生」
 * - [eventId] → `events.id`（CASCADE）：删事件连带删掉排除日，不留孤儿
 * - [exDate] = 本地日历日（[java.time.LocalDate.toEpochDay] 的天数）
 *   - 为什么用 epochDay 而不是毫秒时间戳：**跨时区不会漂**
 *     （毫秒时间戳在 UTC+8 的「当天 00:00」到 UTC-5 的「当天 00:00」不是同一个值）
 *   - 为什么不用 ISO 字符串：排序 / 比较都要转字符串，慢且容易写错格式
 *
 * ## 与 RRULE 字符串的关系
 *
 * 排除日**同时**冗余写在 `events.rrule` 的 `EXDATE=` 段里：
 *
 * - 表 = 权威存储（可查询、可按事件批量读写）
 * - 字符串 = 备份载体（备份里存的是 `events.rrule` 字符串，
 *   排除日跟着它走，恢复时不用改备份格式）
 *
 * 两边由 Repository 同步写入，读的时候取**并集** —— 即使某一边丢了，
 * 也不会把「被排除的那天」又冒出来。
 */
@Entity(
    tableName = "event_exdates",
    foreignKeys = [
        ForeignKey(
            entity = EventEntity::class,
            parentColumns = ["id"],
            childColumns = ["eventId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        // 唯一索引：同一个事件的同一天只能排除一次
        // （同时也是「按 eventId 查」走的那条索引 —— 最左前缀就是 eventId）
        Index(value = ["eventId", "exDate"], unique = true),
    ],
)
@Serializable
data class EventExDateEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属事件（外键 → `events.id`，ON DELETE CASCADE） */
    @ColumnInfo(name = "eventId")
    val eventId: Long,

    /** 被排除的发生日（本地日历日 = [java.time.LocalDate.toEpochDay]） */
    @ColumnInfo(name = "exDate")
    val exDate: Long,
)
