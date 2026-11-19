package com.example.personalassistant.feature.timetable.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * 成绩记录实体 —— 「一门课」的**一次**成绩
 *
 * ## 与 `courses` 表的关系
 *
 * `courses.gradePoint` / `courses.credit` 是「这门课现在是多少分」——
 * 一个数字，改一次就没了历史。这张表记的是「这门课**每一次**考了多少分」。
 *
 * 一门课可以有多条记录（期初 / 期中 / 期末 / 补考），
 * 「初学成绩 vs 现有成绩」的对比就是取最早的与最新的。
 *
 * ## 设计要点
 * - courseId: 外键 → `courses.id`，`ON DELETE CASCADE`（删课连带删记录）
 * - semester: **冗余存一份**学期名。课可能被删掉，但成绩记录要留得住 ——
 *   记录里得能看出「这是哪一学期的分」。注意它**不是**外键（`semesters` 表的删除会
 *   把课表的 semester 置空，成绩记录不该跟着被清）。
 * - credit: **记录时的学分快照**。加权统计针对「这条成绩记录」——
 *   课程后来改了学分，不该篡改历史加权值（否则 2024 年的平均分会被 2026 年的学分配额重算）。
 * - type: 字符串（`INITIAL` / `MIDTERM` / `FINAL` / `MAKEUP`），理由见
 *   [com.example.personalassistant.core.academic.CourseRecordType]。
 * - recordedAt: 记录时间。排序与「哪条是现有成绩」全靠它。
 *
 * ## ⚠️ **没有 gradePoint 列**
 *
 * 绩点由 `score` 按**当前**的 [com.example.personalassistant.core.academic.GpaRule] 实时换算，
 * 不落库 —— 理由见
 * [com.example.personalassistant.feature.timetable.domain.model.CourseRecord] 的 KDoc。
 *
 * ## ⚠️ **没有任何一列写 DEFAULT**
 *
 * 实体上没有 `@ColumnInfo(defaultValue = ...)`，所以
 * [com.example.personalassistant.core.database.Migration_22_23] 的建表语句里
 * 也不能有 `DEFAULT` —— Room 2.6 的列比对是**双向**的：
 * 数据库有 DEFAULT 而实体没声明，同样算不匹配，
 * 运行期直接抛 `Migration didn't properly handle: course_records`。
 */
@Entity(
    tableName = "course_records",
    indices = [
        Index("courseId"),
        Index(value = ["courseId", "recordedAt"])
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
data class CourseRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属课程 id（→ courses.id，删课连带删记录） */
    @ColumnInfo(name = "courseId")
    val courseId: Long,

    /** 学期名（快照：课被删 / 改学期后，这条记录仍记着自己属于哪一学期） */
    @ColumnInfo(name = "semester")
    val semester: String,

    /** 百分制分数，0~100 */
    @ColumnInfo(name = "score")
    val score: Double,

    /** 记录时的学分快照（课程后来改学分不改这一列） */
    @ColumnInfo(name = "credit")
    val credit: Double,

    /** 记录类型：INITIAL / MIDTERM / FINAL / MAKEUP（存字符串，理由见 CourseRecordType） */
    @ColumnInfo(name = "type")
    val type: String,

    /** 记录时间（排序与「初学 vs 现有」的判定都靠它） */
    @ColumnInfo(name = "recordedAt")
    val recordedAt: Long,

    /** 备注 */
    @ColumnInfo(name = "note")
    val note: String? = null,
)
