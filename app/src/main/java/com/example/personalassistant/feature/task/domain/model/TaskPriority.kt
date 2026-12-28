package com.example.personalassistant.feature.task.domain.model

import kotlinx.serialization.Serializable

/** 任务优先级。紧急和重要直接属于优先级语义，矩阵不再凭截止日期推断。 */
@Serializable
enum class TaskPriority(
    val dbValue: Int,
    val label: String,
    val rank: Int,
) {
    NONE(1, "无优先级", rank = 0),
    NOT_URGENT_NOT_IMPORTANT(0, "不紧急且不重要", rank = 1),
    URGENT_NOT_IMPORTANT(3, "紧急但不重要", rank = 3),
    NOT_URGENT_IMPORTANT(2, "不紧急但重要", rank = 5),
    URGENT_IMPORTANT(4, "紧急且重要", rank = 7);

    companion object {
        @Deprecated("旧三档与四象限名称，仅保留读取旧代码和测试的兼容别名")
        val LOW = NOT_URGENT_NOT_IMPORTANT
        @Deprecated("旧优先级名称，请使用任务的具体紧急与重要语义")
        val MEDIUM = URGENT_NOT_IMPORTANT
        @Deprecated("旧优先级名称，请使用任务的具体紧急与重要语义")
        val HIGH = NOT_URGENT_IMPORTANT
        @Deprecated("旧优先级名称，请使用任务的具体紧急与重要语义")
        val NORMAL = NOT_URGENT_NOT_IMPORTANT
        @Deprecated("旧优先级名称，请使用任务的具体紧急与重要语义")
        val URGENT = URGENT_IMPORTANT

        /** v31 使用与紧急 / 重要组合对应的 0..4；旧备份由 LegacyTaskDecoder 转换。 */
        fun fromDb(value: Int): TaskPriority = entries.firstOrNull { it.dbValue == value } ?: NONE

        /** 旧优先级按原相对顺序映射，供 v30 迁移和旧备份共用。 */
        fun fromLegacyDb(value: Int): TaskPriority = when (value) {
            0 -> NONE
            3 -> NOT_URGENT_NOT_IMPORTANT
            1 -> URGENT_NOT_IMPORTANT
            2 -> NOT_URGENT_IMPORTANT
            4 -> URGENT_IMPORTANT
            else -> NONE
        }
    }
}
