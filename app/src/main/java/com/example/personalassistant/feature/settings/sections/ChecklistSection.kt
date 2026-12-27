package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.task.domain.model.ChecklistDefaults
import com.example.personalassistant.feature.task.domain.model.TaskListWithCount
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.ChecklistDefaultsViewModel

/** 清单默认值设置（v3 属性行 + 弹窗选择，选完即保存）。 */
@Composable
fun ChecklistSection(
    lists: List<TaskListWithCount> = emptyList(),
    modifier: Modifier = Modifier,
    viewModel: ChecklistDefaultsViewModel = hiltViewModel(),
) {
    val defaults by viewModel.defaults.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf(ChecklistDefaults()) }
    var seeded by remember { mutableStateOf(false) }
    LaunchedEffect(defaults) {
        if (!seeded) {
            draft = defaults
            seeded = true
        }
    }

    var showListDialog by remember { mutableStateOf(false) }
    var showPriorityDialog by remember { mutableStateOf(false) }
    var showReminderDialog by remember { mutableStateOf(false) }

    val listOptions = remember(lists) {
        buildList {
            add(null to "跟着当前清单")
            lists.filter { !it.list.isArchived }.forEach { add(it.list.id to it.list.displayName) }
        }
    }
    val selectedListLabel =
        listOptions.firstOrNull { it.first == draft.defaultListId }?.second ?: "跟着当前清单"

    Column(modifier = modifier.fillMaxWidth()) {
        ModuleHeader(icon = Icons.Rounded.Checklist, title = "清单")
        GroupEntryRow(
            title = "默认清单",
            value = selectedListLabel,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Checklist,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { showListDialog = true },
        )
        GroupEntryRow(
            title = "默认优先级",
            value = draft.defaultPriority.label,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Flag,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { showPriorityDialog = true },
        )
        GroupEntryRow(
            title = "默认提醒",
            value = draft.defaultReminderMinutesBefore?.let { "提前 $it 分钟" } ?: "不提醒",
            valueMuted = draft.defaultReminderMinutesBefore == null,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Alarm,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { showReminderDialog = true },
        )
    }

    if (showListDialog) {
        AlertDialog(
            onDismissRequest = { showListDialog = false },
            title = { Text("默认清单") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    listOptions.forEach { (id, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = draft.copy(defaultListId = id)
                                    draft = updated
                                    viewModel.save(updated)
                                    showListDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = draft.defaultListId == id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showListDialog = false }) { Text("取消") }
            },
        )
    }

    if (showPriorityDialog) {
        AlertDialog(
            onDismissRequest = { showPriorityDialog = false },
            title = { Text("默认优先级") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TaskPriority.entries.forEach { priority ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = draft.copy(defaultPriority = priority)
                                    draft = updated
                                    viewModel.save(updated)
                                    showPriorityDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = draft.defaultPriority == priority,
                                onClick = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(priority.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPriorityDialog = false }) { Text("取消") }
            },
        )
    }

    if (showReminderDialog) {
        var reminderText by remember(draft.defaultReminderMinutesBefore) {
            mutableStateOf(draft.defaultReminderMinutesBefore?.toString().orEmpty())
        }
        val minutes = reminderText.trim().toIntOrNull()
        val valid = reminderText.isBlank() || (minutes != null && minutes >= 0)
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            title = { Text("默认提醒") },
            text = {
                OutlinedTextField(
                    value = reminderText,
                    onValueChange = { reminderText = it },
                    label = { Text("提前提醒（分钟），留空 = 不提醒") },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = draft.copy(
                            defaultReminderMinutesBefore =
                            reminderText.trim().toIntOrNull()?.takeIf { it >= 0 },
                        )
                        draft = updated
                        viewModel.save(updated)
                        showReminderDialog = false
                    },
                    enabled = valid,
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showReminderDialog = false }) { Text("取消") }
            },
        )
    }
}
