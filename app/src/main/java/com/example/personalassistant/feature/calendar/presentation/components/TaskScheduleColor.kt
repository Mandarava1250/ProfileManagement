package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.ui.graphics.Color
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskCategory

/**
 * 日程块（带时段的任务）在日历时间轴上的颜色。
 *
 * ## 为什么任务也要分类色（Phase 33）
 *
 * 「新建事件」合并进「新建任务」之后，日程就是**带时段的任务**了。
 * 日历里事件块用的是事件分类色（[com.example.personalassistant.feature.calendar.domain.model.EventCategory].color），
 * 任务块如果还是统一的主题色，同一条时间轴上两种块看起来像两回事。
 *
 * 这里按**任务分类**上色 —— 跟清单页里的分类竖条共用同一份色板
 * （[TaskCategory.PRESETS]）。分类名对不上预设（用户自建的分类）就退回主题色。
 */
internal fun taskScheduleColor(task: Task, fallback: Color): Color {
    val category = task.category ?: return fallback
    val preset = TaskCategory.PRESETS.firstOrNull { it.name == category } ?: return fallback
    return try {
        // colorHex 形如 "#FFCDD2" —— Compose 的 Color 没有 String 重载，先解析成 ARGB
        Color(android.graphics.Color.parseColor(preset.colorHex))
    } catch (e: IllegalArgumentException) {
        // 脏数据不能让整个时间轴崩
        fallback
    }
}
