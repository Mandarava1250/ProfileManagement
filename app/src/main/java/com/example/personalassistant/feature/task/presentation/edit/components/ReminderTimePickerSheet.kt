package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.runtime.Composable

/**
 * 提醒时间选择 BottomSheet。
 *
 * Phase 33：实现搬到 [DateTimePickerSheet] 去了 —— 老版本把 DatePicker + TimePicker
 * 叠在一个不可滚动的 Column 里，底部「确定」按钮被挤出屏幕，用户根本提交不了。
 * 现在两个场景（截止日期 / 提醒时间）共用同一个组件，布局问题只修一次。
 *
 * @param initialMillis 初始值（null = 默认一小时后的整点）
 * @param onConfirm 回调；null 表示「不提醒」
 * @param onDismiss 仅关闭，不提交
 */
@Composable
fun ReminderTimePickerSheet(
    initialMillis: Long?,
    onConfirm: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    DateTimePickerSheet(
        initialMillis = initialMillis,
        title = "设置提醒",
        subtitle = "选择提醒的日期与时间",
        clearLabel = "不提醒",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
