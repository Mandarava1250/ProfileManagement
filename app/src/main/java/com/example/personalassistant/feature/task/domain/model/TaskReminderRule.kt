package com.example.personalassistant.feature.task.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** 一条提醒规则：要么是绝对时间，要么相对开始/结束/截止时间提前若干分钟。 */
@Serializable
data class TaskReminderRule(
    val id: String = UUID.randomUUID().toString(),
    val timeMillis: Long? = null,
    val offsetMinutes: Int? = null,
    val atEnd: Boolean = false,
) {
    init {
        require((timeMillis == null) != (offsetMinutes == null)) {
            "提醒必须且只能指定绝对时间或相对分钟数之一"
        }
        require(offsetMinutes == null || offsetMinutes >= 0) { "提醒提前分钟数不能为负" }
    }

    val isRelative: Boolean get() = offsetMinutes != null

    companion object {
        fun relative(offsetMinutes: Int, atEnd: Boolean = false) = TaskReminderRule(
            offsetMinutes = offsetMinutes,
            atEnd = atEnd,
        )

        fun at(timeMillis: Long) = TaskReminderRule(timeMillis = timeMillis)
    }
}

/** 与列表位置相同；提醒调度器据此生成互不覆盖的稳定请求编号。 */
const val MAX_TASK_REMINDERS: Int = 16

