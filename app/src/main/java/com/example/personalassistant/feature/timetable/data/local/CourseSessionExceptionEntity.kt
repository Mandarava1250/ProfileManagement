package com.example.personalassistant.feature.timetable.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * 课时例外实体 —— 某门课在**某一天**的临时安排（Phase 30 P6 调课 / 请假）
 *
 * ## 它解决什么
 *
 * 课表本身是「每周重复」的规则（周几、几点、第几周）。但现实里总有个别例外：
 * - 这周停课（老师开会 / 实验室封闭）
 * - 这节课改到别的日子（跟别的课撞了，换个时间）
 *
 * 这些**不该**去改课程本身 —— 课程规则要保持「每周重复」，
 * 否则改一次课就永久改了整学期的课表。
 *
 * ## ⚠️ 为什么**不外键** `course_sessions.id`
 *
 * `upsertCourseWithSessions` 是「**全删再全插**」：每次保存课程，
 * 同一门课的所有 `course_sessions` 行都会先被删掉再重新插入，
 * **id 全部重新生成**（`TimetableRepositoryImpl.kt:142-148`）。
 *
 * 所以例外记录若指向 `course_sessions.id`，用户改一次课表，
 * 之前记的调课记录就全成了孤儿 —— 而且是**静默**变成孤儿（外键还是合法的，
 * 只是指向了另一节课）。
 *
 * 现在的做法：例外只外键到 `courses.id`（课程本体不随保存重写），
 * 用 `(courseId, date)` 唯一索引保证「一门课一天最多一条例外」。
 *
 * ## 字段口径
 *
 * - [date]：原定日期（当天 00:00 的毫秒时间戳），**不是**课程的第几周
 * - [type]：0=停课，1=改期
 * - [movedToDate] / [movedStartTime] / [movedEndTime]：改期后的新日期与时段；
 *   **停课时全为 null**，改期时 [movedToDate] 必填
 * - [movedStartTime] / [movedEndTime]：当天分钟数（0-1439），与日期无关
 *
 * ## ⚠️ 可空列**不写** DEFAULT
 *
 * Room 2.6 的列比对是**双向**的：SQL 里写了 `DEFAULT NULL` 而实体没声明 `defaultValue`，
 * 同样算不匹配，运行期直接抛 `Migration didn't properly handle`。
 * 可空列天然不需要 DEFAULT（见 `Migration_21_22` 的 `weeks`）。
 */
@Entity(
    tableName = "course_session_exceptions",
    indices = [
        Index("courseId"),
        Index(value = ["courseId", "date"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.NO_ACTION
        )
    ]
)
@Serializable
data class CourseSessionExceptionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属课程 id（→ courses.id，删课连带删例外） */
    @ColumnInfo(name = "courseId")
    val courseId: Long,

    /** 原定日期（当天 00:00 的毫秒时间戳） */
    @ColumnInfo(name = "date")
    val date: Long,

    /** 0=停课，1=改期 */
    @ColumnInfo(name = "type")
    val type: Int,

    /** 改期后的新日期（当天 00:00 的毫秒时间戳）；停课时为 null */
    @ColumnInfo(name = "movedToDate")
    val movedToDate: Long? = null,

    /** 改期后的开始时间（当天分钟数 0-1439）；停课时为 null */
    @ColumnInfo(name = "movedStartTime")
    val movedStartTime: Int? = null,

    /** 改期后的结束时间（当天分钟数 0-1439）；停课时为 null */
    @ColumnInfo(name = "movedEndTime")
    val movedEndTime: Int? = null,

    /** 备注（"期中考调课" 之类） */
    @ColumnInfo(name = "note")
    val note: String? = null,
)
