package com.example.personalassistant.feature.task.presentation.edit

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.edit.components.CategoryPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.ReminderTimePickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.RepeatRulePickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskAmountEditSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskAttachmentPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskCategoryManageSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskDescriptionField
import com.example.personalassistant.feature.task.presentation.edit.components.TaskHolidayStrategySheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskListPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskMoreAttributesSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskPlainTextField
import com.example.personalassistant.feature.task.presentation.edit.components.TaskPriorityPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskSchedulePickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskSubtaskEditSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskTagPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskTemplateSheet
import com.example.personalassistant.feature.task.presentation.components.taskPriorityInk
import com.example.personalassistant.feature.task.presentation.components.ImageAttachmentPreviewDialog
import com.example.personalassistant.feature.task.presentation.components.TaskAttachmentCard
import com.example.personalassistant.feature.task.presentation.components.isImageAttachment
import com.example.personalassistant.feature.task.presentation.components.openAttachmentExternally
import kotlinx.coroutines.delay

/**
 * 任务编辑页（新建 / 编辑复用）
 *
 * - 顶部 AppBar：返回 + 标题（"新建任务" / "编辑任务"）+ 保存按钮（编辑模式额外有删除）
 * - 主体：标题 / 描述 / 优先级 / 截止日期 / 子清单
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TaskEditScreen(
    taskId: Long,
    onBack: () -> Unit,
    inModalSheet: Boolean = false,
    viewModel: TaskEditViewModel = hiltViewModel(),
    onOpenFullScreen: (() -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val titleFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var showPriorityPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }
    var showAttachmentPicker by remember { mutableStateOf(false) }
    var showAmountEditor by remember { mutableStateOf(false) }
    var showSubtaskEditor by remember { mutableStateOf(false) }
    var showHolidayPicker by remember { mutableStateOf(false) }
    var showAttributeSheet by remember { mutableStateOf(false) }
    var showTemplateSheet by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var previewAttachment by remember { mutableStateOf<StoredAttachment?>(null) }

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onBack()
    }
    LaunchedEffect(state.isLoading) {
        if (!state.isLoading) {
            // 等页面和底部 Sheet 完成首帧布局后再聚焦，避免输入法请求被窗口忽略。
            delay(450)
            titleFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = viewModel::onPermissionResult,
    )
    LaunchedEffect(state.shouldRequestNotificationPermission) {
        if (state.shouldRequestNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            viewModel.consumeShouldRequestNotificationPermission()
        }
    }

    val hasDate = state.dueDate != null || state.startAt != null || state.endAt != null
    val hasMoreValues = state.category != null ||
        state.amountText.isNotBlank() ||
        state.selectedTagIds.isNotEmpty() ||
        state.repeatRule != RepeatRule.None ||
        state.reminderRules.isNotEmpty() ||
        state.reminderTime != null ||
        state.reminderOffsetMinutes != null ||
        state.subTasks.isNotEmpty() ||
        state.attachments.isNotEmpty()
    val priorityToolTint = taskPriorityInk(
        priority = state.priority,
        colors = LocalAppColors.current,
        neutral = MaterialTheme.colorScheme.outline,
    )

    Scaffold(
        topBar = {
            if (!inModalSheet) {
                AppTopBar(
                    title = {
                        Text(
                            if (state.isNew) {
                                stringResource(R.string.task_new_title)
                            } else {
                                stringResource(R.string.task_edit_title)
                            },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                            )
                        }
                    },
                    actions = {
                        if (!state.isNew) {
                            IconButton(onClick = viewModel::delete) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "删除",
                                )
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .then(if (inModalSheet) Modifier else Modifier.imePadding()),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TaskEditorToolButton(
                        icon = Icons.Rounded.CalendarMonth,
                        description = "日期与时间",
                        active = hasDate,
                        onClick = viewModel::toggleDatePicker,
                    )
                    TaskEditorToolButton(
                        icon = Icons.Rounded.Flag,
                        description = "优先级",
                        active = state.priority != TaskPriority.NONE,
                        activeTint = priorityToolTint,
                        onClick = { showPriorityPicker = true },
                    )
                    TaskEditorToolButton(
                        icon = Icons.Rounded.FolderOpen,
                        description = "清单",
                        active = state.listId != TaskList.INBOX_ID,
                        onClick = viewModel::toggleListPicker,
                    )
                    Box {
                        TaskEditorToolButton(
                            icon = Icons.Rounded.MoreHoriz,
                            description = "更多",
                            active = hasMoreValues,
                            onClick = { showMoreMenu = true },
                        )
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            modifier = Modifier.width(176.dp),
                        ) {
                            MoreMenuItem("标签", Icons.Rounded.Label) {
                                showMoreMenu = false
                                showTagPicker = true
                            }
                            MoreMenuItem("附件", Icons.Rounded.AttachFile) {
                                showMoreMenu = false
                                showAttachmentPicker = true
                            }
                            MoreMenuItem("模板", Icons.Rounded.Add) {
                                showMoreMenu = false
                                showTemplateSheet = true
                            }
                            MoreMenuItem("任务属性", Icons.Rounded.Tune) {
                                showMoreMenu = false
                                showAttributeSheet = true
                            }
                            if (inModalSheet && onOpenFullScreen != null) {
                                MoreMenuItem("全屏", Icons.Rounded.OpenInFull) {
                                    showMoreMenu = false
                                    onOpenFullScreen()
                                }
                            }
                            if (state.isNew) {
                                MoreMenuItem("清除编辑", Icons.Rounded.Delete) {
                                    showMoreMenu = false
                                    showClearConfirm = true
                                }
                            }
                            MoreMenuItem("设置", Icons.Rounded.Settings) {
                                showMoreMenu = false
                                onOpenSettings()
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    FilledIconButton(
                        onClick = viewModel::save,
                        enabled = state.canSave,
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "保存",
                        )
                    }
                }
            }
        },
    ) { padding ->
        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            TaskPlainTextField(
                value = state.title,
                onValueChange = viewModel::onTitleChange,
                placeholder = "标题",
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 21.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(titleFocusRequester),
            )
            state.titleError?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            TaskDescriptionField(
                description = state.description,
                attachments = state.attachments,
                onValueChange = { value, removedOrdinals ->
                    viewModel.onDescriptionChange(value, removedOrdinals)
                },
                onAttachmentClick = { attachment ->
                    if (attachment.isImageAttachment) {
                        previewAttachment = attachment
                    } else {
                        openAttachmentExternally(context, attachment)
                    }
                },
                textColor = MaterialTheme.colorScheme.onSurface,
                hintColor = MaterialTheme.colorScheme.outline,
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.attachments.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "附件",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${state.attachments.size} 个",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.attachments.forEach { attachment ->
                        TaskAttachmentCard(
                            attachment = attachment,
                            onClick = {
                                if (attachment.isImageAttachment) {
                                    previewAttachment = attachment
                                } else {
                                    openAttachmentExternally(context, attachment)
                                }
                            },
                            onRemove = { viewModel.removeAttachment(attachment.uri) },
                            imageMaxHeight = 200.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (state.showDatePicker) {
        TaskSchedulePickerSheet(
            dueDate = state.dueDate,
            startAt = state.startAt,
            endAt = state.endAt,
            hasCustomEndTime = state.hasCustomEndTime,
            onConfirm = viewModel::onScheduleSelected,
            onDismiss = viewModel::toggleDatePicker,
        )
    }
    if (showPriorityPicker) {
        TaskPriorityPickerSheet(
            current = state.priority,
            onSelect = viewModel::onPriorityChange,
            onDismiss = { showPriorityPicker = false },
        )
    }
    if (showTagPicker) {
        TaskTagPickerSheet(
            tags = state.availableTags,
            selectedIds = state.selectedTagIds,
            onToggle = viewModel::toggleTag,
            onCreateTag = viewModel::createAndSelectTag,
            onDismiss = { showTagPicker = false },
        )
    }
    if (showAttachmentPicker) {
        TaskAttachmentPickerSheet(
            attachments = state.attachments,
            isImporting = state.isImportingAttachments,
            onPicked = viewModel::addAttachments,
            onRemove = viewModel::removeAttachment,
            onDismiss = { showAttachmentPicker = false },
        )
    }
    previewAttachment?.let { attachment ->
        ImageAttachmentPreviewDialog(
            attachment = attachment,
            onDismiss = { previewAttachment = null },
        )
    }
    if (showAmountEditor) {
        TaskAmountEditSheet(
            amountText = state.amountText,
            error = state.amountError,
            onValueChange = viewModel::onAmountChange,
            onDismiss = { showAmountEditor = false },
        )
    }
    if (showSubtaskEditor) {
        TaskSubtaskEditSheet(
            subTasks = state.subTasks,
            input = state.newSubTaskInput,
            onInputChange = viewModel::onNewSubTaskInputChange,
            onAdd = viewModel::addSubTask,
            onToggle = viewModel::toggleSubTaskComplete,
            onDelete = viewModel::deleteSubTask,
            onDismiss = { showSubtaskEditor = false },
        )
    }
    if (showHolidayPicker) {
        TaskHolidayStrategySheet(
            current = state.holidayStrategy,
            enabled = state.isHolidayStrategyEnabled,
            onChange = viewModel::onHolidayStrategyChange,
            onDismiss = { showHolidayPicker = false },
        )
    }
    if (showAttributeSheet) {
        TaskMoreAttributesSheet(
            category = state.category,
            reminder = state.reminderLabel,
            repeat = state.repeatRuleLabel,
            holidayStrategy = state.holidayStrategyLabel,
            amount = state.amountText,
            subtasks = state.subTaskProgress.label.ifBlank { "未设置" },
            onCategory = {
                showAttributeSheet = false
                viewModel.toggleCategorySheet()
            },
            onReminder = {
                showAttributeSheet = false
                viewModel.toggleReminderPicker()
            },
            onRepeat = {
                showAttributeSheet = false
                viewModel.toggleRepeatRuleSheet()
            },
            onHolidayStrategy = {
                showAttributeSheet = false
                showHolidayPicker = true
            },
            onAmount = {
                showAttributeSheet = false
                showAmountEditor = true
            },
            onSubtasks = {
                showAttributeSheet = false
                showSubtaskEditor = true
            },
            onDismiss = { showAttributeSheet = false },
        )
    }
    if (showTemplateSheet) {
        TaskTemplateSheet(
            templates = state.templates,
            onApply = viewModel::applyTemplate,
            onDelete = viewModel::deleteTemplate,
            onSaveCurrent = viewModel::saveAsTemplate,
            onDismiss = { showTemplateSheet = false },
        )
    }
    if (state.showCategorySheet) {
        CategoryPickerSheet(
            currentCategoryName = state.category,
            categories = state.categoryChips,
            onSelect = { viewModel.onCategoryChange(it) },
            onCreate = { viewModel.onCategoryCreate(it) },
            onManage = { viewModel.showCategoryManageSheet() },
            onDismiss = viewModel::toggleCategorySheet,
        )
    }
    if (state.showCategoryManageSheet) {
        TaskCategoryManageSheet(
            categories = state.categoryChips,
            onCreate = { name, color -> viewModel.onCategoryManageCreate(name, color) },
            onRename = { id, name -> viewModel.onCategoryRename(id, name) },
            onDelete = { id -> viewModel.onCategoryDelete(id) },
            onColorChange = { id, color -> viewModel.onCategoryColorChange(id, color) },
            onDismiss = viewModel::dismissCategoryManageSheet,
        )
    }
    if (state.showListPicker) {
        TaskListPickerSheet(
            currentListId = state.listId,
            lists = state.taskLists,
            onSelect = { viewModel.onListChange(it) },
            onDismiss = viewModel::toggleListPicker,
        )
    }
    if (state.showRepeatRuleSheet) {
        RepeatRulePickerSheet(
            current = state.repeatRule,
            anchorDate = state.dueDate?.let {
                java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            } ?: java.time.LocalDate.now(),
            onConfirm = { viewModel.onRepeatRuleChange(it) },
            onDismiss = viewModel::toggleRepeatRuleSheet,
        )
    }
    if (state.showReminderPicker) {
        ReminderTimePickerSheet(
            initialRules = state.reminderRules,
            hasRelativeBase = state.hasReminderBase,
            initialPersistent = state.persistentReminder,
            recentOffsets = state.recentReminderOffsets,
            onConfirm = { rules, persistent ->
                viewModel.onReminderRulesSelected(rules, persistent)
            },
            onRequestDate = {
                viewModel.toggleReminderPicker()
                viewModel.toggleDatePicker()
            },
            onDismiss = viewModel::toggleReminderPicker,
        )
    }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清除编辑内容？") },
            text = { Text("标题、属性、步骤、附件和已保存的新建任务草稿都会清空。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearEdit()
                        showClearConfirm = false
                    },
                ) { Text("清除") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun TaskEditorToolButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    onClick: () -> Unit,
    activeTint: Color? = null,
) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (active) {
                activeTint ?: MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline
            },
        )
    }
}

@Composable
private fun MoreMenuItem(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text) },
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null) },
    )
}
