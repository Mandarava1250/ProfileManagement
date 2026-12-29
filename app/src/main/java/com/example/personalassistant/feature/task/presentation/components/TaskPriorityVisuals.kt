package com.example.personalassistant.feature.task.presentation.components

import androidx.compose.ui.graphics.Color
import com.example.personalassistant.core.ui.theme.AppSemanticColors
import com.example.personalassistant.feature.task.domain.model.TaskPriority

/** 任务优先级在界面上的唯一语义色映射。 */
internal data class TaskPriorityVisual(
    val ink: Color,
    val container: Color,
)

/** `NONE` 使用各页面的中性前景色，不在这里绑定某一个主题。 */
internal fun taskPriorityVisual(
    priority: TaskPriority,
    colors: AppSemanticColors,
): TaskPriorityVisual? = when (priority) {
    TaskPriority.URGENT_IMPORTANT -> TaskPriorityVisual(
        ink = colors.priorityHighInk,
        container = colors.priorityHighContainer,
    )
    TaskPriority.NOT_URGENT_IMPORTANT -> TaskPriorityVisual(
        ink = colors.priorityMediumInk,
        container = colors.priorityMediumContainer,
    )
    TaskPriority.URGENT_NOT_IMPORTANT -> TaskPriorityVisual(
        ink = colors.priorityBlueInk,
        container = colors.priorityBlueContainer,
    )
    TaskPriority.NOT_URGENT_NOT_IMPORTANT -> TaskPriorityVisual(
        ink = colors.priorityTealInk,
        container = colors.priorityTealContainer,
    )
    TaskPriority.NONE -> null
}

internal fun taskPriorityInk(
    priority: TaskPriority,
    colors: AppSemanticColors,
    neutral: Color,
): Color = taskPriorityVisual(priority, colors)?.ink ?: neutral
