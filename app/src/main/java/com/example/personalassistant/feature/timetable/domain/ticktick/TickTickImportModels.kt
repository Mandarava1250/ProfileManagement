package com.example.personalassistant.feature.timetable.domain.ticktick

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 滴答清单（TickTick）导出文件的**数据模型**
 *
 * ## 文件从哪来
 *
 * 滴答清单 App → 设置 → 备份 → 导出（JSON），得到一个 `.json` 文件。
 * 里面长这样（节选）：
 *
 * ```json
 * {
 *   "tasks": [
 *     {
 *       "id": "6xxxx",
 *       "projectId": "6yyy",
 *       "title": "离散数学",
 *       "content": "教室：泰贤A204\n教师：杨海",
 *       "startDate": "2026-09-02T080000+0800",
 *       "dueDate": "2026-09-02T094000+0800",
 *       "repeatFlag": "2",
 *       "repeatOption": "{\"type\":\"rrule\",\"other\":\"FREQ=WEEKLY;BYDAY=MO,WE,FR\"}",
 *       "repeatFrom": "2026-09-01T000000+0800",
 *       "repeatTo": "2026-12-31T000000+0800"
 *     }
 *   ],
 *   "project": [ { "id": "6yyy", "name": "课程表" } ],
 *   "tag": []
 * }
 * ```
 *
 * ## 为什么字段全是可空的
 *
 * 滴答清单在不同版本 / 不同端（App / Web / 桌面）导出的字段**并不一致**：
 * 有的版本没有 `repeatOption`，有的版本把它写成字符串、有的写成对象，
 * 甚至同一个字段在不同导出里可能是 `null`。
 *
 * 字段声明成非空 + 默认值，一旦遇到 `null` 就整份文件解析失败 ——
 * 用户只是换了个版本的滴答清单导出，导入就整个不能用。
 *
 * 所以这里**全部可空**，把「这个版本有没有这个字段」的判断推到解析层去做。
 *
 * ## `repeatOption` 用 [JsonElement]
 *
 * 它的形态至少有三种：
 * 1. 一个 JSON **对象**：`{"type":"rrule","other":"FREQ=WEEKLY;BYDAY=MO"}`
 * 2. 一个 JSON **字符串**（内容又是一段 JSON）：`"{\"type\":\"rrule\",...}"`
 * 3. 直接是 **rrule 串**：`"FREQ=WEEKLY;BYDAY=MO"`
 *
 * 用 [JsonElement] 一网打尽 —— 具体怎么拆，交给 [TickTickCourseParser]。
 */
@Serializable
data class TickTickBackup(
    val tasks: List<TickTickTask> = emptyList(),
    val project: List<TickTickProject> = emptyList(),
    val tag: List<TickTickTag> = emptyList(),
)

/**
 * 滴答清单的**一个任务**
 *
 * 「课程」在本项目里对应滴答清单里**一个每周重复的任务**：
 * 标题 = 课程名，`repeatOption` 的 BYDAY = 上课的星期，
 * `startDate` / `dueDate` = 上课时间。
 */
@Serializable
data class TickTickTask(
    val id: String? = null,
    val projectId: String? = null,
    /** 任务标题 = 课程名 */
    val title: String? = null,
    /** 正文 —— 教师 / 教室通常写在这里 */
    val content: String? = null,
    /** 详细描述 —— 备用来源 */
    val desc: String? = null,
    /** 开始时间，形如 `2026-09-02T080000+0800` */
    val startDate: String? = null,
    /** 结束时间，形如 `2026-09-02T094000+0800` */
    val dueDate: String? = null,
    /** 是否全天任务 —— 全天任务没有节次，导入时跳过 */
    val isAllDay: Boolean? = null,
    /** 重复类型：`"0"`不重复 `"1"`每天 `"2"`每周 `"3"`每月 `"4"`每年 */
    val repeatFlag: String? = null,
    /** 重复开始日期 */
    val repeatFrom: String? = null,
    /** 重复结束日期 —— 用来推算「第几周到第几周」 */
    val repeatTo: String? = null,
    /** 重复间隔（周） */
    val repeatInterval: Int? = null,
    /** 重复规则（形态见 [TickTickBackup] 的说明） */
    val repeatOption: JsonElement? = null,
    /** 少数导出把 rrule 直接摊在顶层 */
    val rrule: String? = null,
    /** `"repeat"` / `"normal"` */
    val kind: String? = null,
    /** 时区标识（导出时已按本地时间写死，这里不用它换算） */
    val timeZone: String? = null,
    /** 标签 */
    val tags: List<String>? = null,
    /** 是否已完成 */
    val isCompleted: Boolean? = null,
)

/** 滴答清单的清单（项目） */
@Serializable
data class TickTickProject(
    val id: String? = null,
    val name: String? = null,
    val groupId: String? = null,
    val sortOrder: Int? = null,
    val kind: String? = null,
)

/** 滴答清单的标签 */
@Serializable
data class TickTickTag(
    val id: String? = null,
    val name: String? = null,
)

/**
 * 导入**预览**：解析完之后、落库之前，交给 UI 展示的东西
 *
 * 解析和落库**分成两步** —— 用户得先看见「我导进来了什么」再决定要不要写进课表。
 * 滴答清单里混着各种跟课程无关的任务（购物清单、待办），
 * 直接一把梭写进课表是不可接受的。
 */
data class TickTickImportPreview(
    /** 识别出来的课程 */
    val courses: List<TickTickCourseDraft> = emptyList(),
    /** 被跳过的任务 + 原因（UI 要能解释「为什么少了这几门」） */
    val skipped: List<TickTickSkippedTask> = emptyList(),
) {
    /** 一共识别出几门课 */
    val courseCount: Int get() = courses.size

    /** 一共识别出几个课时 */
    val sessionCount: Int get() = courses.sumOf { it.sessions.size }
}

/**
 * 一门课的**草稿**（还没落库）
 *
 * 字段跟 [com.example.personalassistant.feature.timetable.domain.model.Course] 一一对应，
 * 只是还没有 id、颜色、学期而已。
 */
data class TickTickCourseDraft(
    /** 课程名 */
    val title: String,
    /** 授课教师 */
    val teacher: String = "",
    /** 上课地点 */
    val location: String = "",
    /** 备注（正文里没被识别成教师 / 地点的剩余行） */
    val note: String = "",
    /** 周次规则串（`"1-18"`）；空串 = 全学期 */
    val weeks: String = "",
    /** 这门课的各个上课时段 */
    val sessions: List<TickTickSessionDraft> = emptyList(),
)

/**
 * 一个上课时段的**草稿**
 *
 * @param dayOfWeek 星期几，1=周一 … 7=周日（与项目内口径一致）
 * @param startMinutes 开始时间（当天分钟数，0-1439）
 * @param endMinutes 结束时间（当天分钟数，0-1439）
 * @param startPeriodIndex 命中的开始节；0 = 没命中（按纯时间处理）
 * @param endPeriodIndex 命中的结束节；0 = 没命中
 */
data class TickTickSessionDraft(
    val dayOfWeek: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val startPeriodIndex: Int = 0,
    val endPeriodIndex: Int = 0,
)

/**
 * 被跳过的任务 + 跳过原因
 *
 * 原因要写给用户看（「不是每周重复的任务」比「跳过 3 条」有用得多）。
 */
data class TickTickSkippedTask(
    val title: String,
    val reason: String,
)

/**
 * 导入失败（文件不是滴答清单导出 / 文件损坏 / 没有任务）
 *
 * 单独一个异常类型，好让调用方把「文件不对」和「导入出冲突」区分开 ——
 * 前者是用户拿错文件，后者是数据层面的问题，处理方式完全不同。
 */
class TickTickImportException(message: String) : Exception(message)
