package com.example.personalassistant.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** 日历与清单共用的新建任务按钮，点击后进入同一个任务编辑流程。 */
@Composable
fun NewTaskFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppFab(
        onClick = onClick,
        contentDescription = "新建任务",
        modifier = modifier,
    )
}
