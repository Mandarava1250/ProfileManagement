package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.task.domain.model.TaskDisplayPreferences
import com.example.personalassistant.feature.task.domain.model.TaskQuadrant
import com.example.personalassistant.feature.task.presentation.TaskSettingsViewModel

/** 任务分组的长期设置：象限别名（v3 属性行 + 弹窗编辑）。 */
@Composable
fun TaskSection(
    modifier: Modifier = Modifier,
    viewModel: TaskSettingsViewModel = hiltViewModel(),
    onOpenTemplateSettings: () -> Unit = {},
    onOpenModuleSettings: (() -> Unit)? = null,
) {
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    var drafts by remember { mutableStateOf<Map<TaskQuadrant, String>>(emptyMap()) }
    var seeded by remember { mutableStateOf(false) }
    var showDialog by remember { mutableStateOf(false) }

    LaunchedEffect(preferences) {
        if (!seeded) {
            drafts = TaskQuadrant.entries.associateWith {
                TaskDisplayPreferences.aliasOf(preferences, it)
            }
            seeded = true
        }
    }

    val changed = TaskQuadrant.entries.filter { quadrant ->
        val draft = drafts[quadrant]?.trim().orEmpty()
        draft.isNotEmpty() && draft != TaskDisplayPreferences.aliasOf(preferences, quadrant)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        ModuleHeader(icon = Icons.Rounded.Checklist, title = "任务")
        GroupEntryRow(
            title = "象限别名",
            value = "任务页四象限显示名称",
            valueMuted = true,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Checklist,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { showDialog = true },
        )
        GroupEntryRow(
            title = "模板内容",
            value = "自定义保存任务模板的字段",
            valueMuted = true,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Checklist,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onOpenTemplateSettings,
        )
        if (onOpenModuleSettings != null) {
            GroupEntryRow(
                title = "任务专属设置",
                value = "象限、清单默认值与模板",
                valueMuted = true,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Checklist,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp),
                    )
                },
                onClick = onOpenModuleSettings,
            )
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("象限别名") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "给每个象限起个你顺口的称呼，任务页的 Tab 会跟着变。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    TaskQuadrant.entries.forEach { quadrant ->
                        OutlinedTextField(
                            value = drafts[quadrant].orEmpty(),
                            onValueChange = { text -> drafts = drafts + (quadrant to text) },
                            label = { Text(quadrant.label) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        changed.forEach { quadrant ->
                            viewModel.setAlias(quadrant, drafts[quadrant].orEmpty())
                        }
                        showDialog = false
                    },
                    enabled = changed.isNotEmpty(),
                ) { Text(if (changed.isEmpty()) "保存" else "保存（${changed.size}）") }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("取消") }
            },
        )
    }
}
