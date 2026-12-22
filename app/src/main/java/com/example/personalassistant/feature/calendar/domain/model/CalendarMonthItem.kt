package com.example.personalassistant.feature.calendar.domain.model

enum class CalendarMonthItemKind { EVENT, TASK, COURSE, HABIT }

/** 月视图日期格中的一条事项预览。 */
data class CalendarMonthItem(
    val sourceId: Long,
    val title: String,
    val kind: CalendarMonthItemKind,
    val colorArgb: Long? = null,
    val isCompleted: Boolean = false,
)
