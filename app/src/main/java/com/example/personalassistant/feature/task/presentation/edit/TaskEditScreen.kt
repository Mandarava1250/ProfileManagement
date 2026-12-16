package com.example.personalassistant.feature.task.presentation.edit

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.core.ui.theme.AppSpacing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.holiday.model.HolidayStrategy
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import com.example.personalassistant.core.ui.components.AppDivider
import com.example.personalassistant.core.ui.components.ThinProgressBar
import com.example.personalassistant.feature.task.presentation.edit.components.TaskAttributeRow
import com.example.personalassistant.feature.task.presentation.edit.components.TaskPlainTextField
import com.example.personalassistant.feature.task.presentation.edit.components.TaskSectionTitle
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.edit.components.CategoryPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskCategoryManageSheet
import com.example.personalassistant.feature.task.presentation.edit.components.PriorityPicker
import com.example.personalassistant.feature.task.presentation.components.QuickInputChipRow
import com.example.personalassistant.feature.task.presentation.edit.components.DateTimePickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.ReminderTimePickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskListPickerSheet
import com.example.personalassistant.feature.task.presentation.edit.components.RepeatRulePickerSheet

/**
 * 任务编辑页（新建 / 编辑复用）
 *
 * - 顶部 AppBar：返回 + 标题（"新建任务" / "编辑任务"）+ 保存按钮（编辑模式额外有删除）
 * - 主体：标题 / 描述 / 优先级 / 截止日期 / 子清单
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditScreen(
    taskId: Long,
    onBack: () -> Unit,
    viewModel: TaskEditViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Phase 34: priority / holiday strategy expand-in-place state.
    //
    // TickTick attribute rows open their editor in place rather than laying
    // a pile of controls out on the page. These two need extra state, so it lives
    // at the page level (it cannot live inside the scrolling content).
    var showPriorityPicker by remember { mutableStateOf(false) }
    var showHolidayPicker by remember { mutableStateOf(false) }

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onBack()
    }
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    // ===== Phase 5b：通知权限申请 launcher =====
    // - rememberLauncherForActivityResult 把 Activity 的 onActivityResult 桥接到 Composable
    // - onResult 直接回调 VM；launcher 本身不持有 VM 强引用，VM 重建不影响 launcher
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = viewModel::onPermissionResult,
    )
    // - LaunchedEffect 监听一次性信号 shouldRequestNotificationPermission
    // - true → launcher.launch() 触发系统弹框；launch 后立刻 consume() 置 false 防重组重放
    LaunchedEffect(state.shouldRequestNotificationPermission) {
        if (state.shouldRequestNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            viewModel.consumeShouldRequestNotificationPermission()
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text(if (state.isNew) stringResource(R.string.task_new_title) else stringResource(R.string.task_edit_title)) },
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
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // Phase 34：保存按钮挪到底部固定条（滴答风格）——
        // 顶栏只留返回 + 删除，表单区滚到底就能直接提交。
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    // 窗口是 edge-to-edge，输入法弹出时不会自动顶起布局；
                    // 不给底部栏让出 IME 高度，写标题时「保存」就被键盘盖住了。
                    .imePadding()
                    .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            ) {
                Button(
                    onClick = viewModel::save,
                    enabled = state.canSave,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("保存")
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
                .verticalScroll(rememberScrollState()),
        ) {
            // ============================================================
            // Phase 34（需求 4）：新建任务页按**滴答清单**的视觉语言重做
            //
            // 滴答新建任务的三个视觉签名：
            // 1. **平** —— 没有卡片、没有阴影，区块之间靠 1px 细线分隔
            // 2. **标题是主角** —— 大号无边框输入框，没有 label、没有方框壳
            // 3. **属性行** —— 左边灰图标、右边值、最右尖角；点一下弹选择器
            //
            // 字段一个都没删 —— 标题 / 描述 / 优先级 / 截止 / 分类 / 清单 /
            // 重复 / 节假日 / 提醒 / 日程时段 / 步骤，全都还在，只是重新排了版。
            // ============================================================

            // ===== 标题（滴答的主角：大号无边框输入）=====
            // 标题里的自然语言（明天 / #标签 / ~清单）解析出的 chip 行
            // —— 点 chip 就是把这一项从标题里删掉。
            // 没有 token 时不渲染：QuickInputChipRow 自带 44dp 固定高度，那是给清单页
            // 快速添加条防跳动用的；直接搬过来会变成标题上方一条说不清的空白带。
            // 放在这个 Column 外面，是因为它自己已经带了 lg 内边距，再套一层会缩进 40dp。
            if (state.parsedInput.tokens.isNotEmpty()) {
                QuickInputChipRow(
                    parsed = state.parsedInput,
                    onRemove = viewModel::onRemoveParsedToken,
                )
            }

            Column(modifier = Modifier.padding(horizontal = AppSpacing.lg)) {
                TaskPlainTextField(
                    value = state.title,
                    onValueChange = viewModel::onTitleChange,
                    placeholder = "要做什么？",
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.titleError?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Spacer(Modifier.height(AppSpacing.md))

            // ===== 属性区（滴答的属性行）=====
            AppDivider()
            TaskAttributeRow(
                icon = Icons.Rounded.CalendarMonth,
                label = "日期",
                value = state.dueDateLabel,
                valueIsSet = state.dueDate != null,
                onClick = viewModel::toggleDatePicker,
                onClear = if (state.dueDate != null) viewModel::clearDueDate else null,
            )
            TaskAttributeRow(
                icon = Icons.Rounded.Alarm,
                label = "提醒",
                value = state.reminderLabel,
                valueIsSet = state.reminderTime != null,
                onClick = viewModel::toggleReminderPicker,
            )
            TaskAttributeRow(
                icon = Icons.Rounded.Repeat,
                label = "重复",
                value = state.repeatRuleLabel,
                valueIsSet = state.repeatRule != RepeatRule.None,
                onClick = viewModel::toggleRepeatRuleSheet,
            )
            TaskAttributeRow(
                icon = Icons.Rounded.Schedule,
                label = "开始",
                value = state.startAtLabel,
                valueIsSet = state.startAt != null,
                onClick = viewModel::toggleStartPicker,
            )
            TaskAttributeRow(
                icon = Icons.Rounded.Schedule,
                label = "结束",
                value = state.endAtLabel,
                valueIsSet = state.endAt != null,
                onClick = viewModel::toggleEndPicker,
                onClear = if (state.hasTimeRange) viewModel::clearTimeRange else null,
            )
            TaskAttributeRow(
                icon = Icons.Rounded.Flag,
                label = "优先级",
                value = state.priority.label,
                onClick = { showPriorityPicker = !showPriorityPicker },
            )
            // 优先级：点一下就地展开图标选择（滴答是弹面板，这里就地展开省一次点击）
            if (showPriorityPicker) {
                PriorityPicker(
                    current = state.priority,
                    onSelect = {
                        viewModel.onPriorityChange(it)
                        showPriorityPicker = false
                    },
                    modifier = Modifier.padding(
                        horizontal = AppSpacing.lg,
                        vertical = AppSpacing.xs,
                    ),
                )
            }
            TaskAttributeRow(
                icon = Icons.Rounded.Label,
                label = "分类",
                value = state.category ?: "无分类",
                valueIsSet = state.category != null,
                onClick = viewModel::toggleCategorySheet,
            )
            TaskAttributeRow(
                icon = Icons.Rounded.FolderOpen,
                label = "清单",
                value = state.taskLists.firstOrNull { it.id == state.listId }?.displayName
                    ?: "收集箱",
                onClick = viewModel::toggleListPicker,
            )
            // 节假日策略：只在重复任务下才有意义 —— 点一下就地展开（滴答的属性行都是这个模式）
            if (state.isHolidayStrategyEnabled) {
                TaskAttributeRow(
                    icon = Icons.Rounded.EventAvailable,
                    label = "遇到节假日",
                    value = state.holidayStrategyLabel,
                    onClick = { showHolidayPicker = !showHolidayPicker },
                )
                if (showHolidayPicker) {
                    HolidayStrategyPicker(
                        current = state.holidayStrategy,
                        enabled = state.isHolidayStrategyEnabled,
                        onChange = viewModel::onHolidayStrategyChange,
                    )
                }
            }
            AppDivider()

            // ===== 描述 =====
            TaskSectionTitle("描述")
            TaskPlainTextField(
                value = state.description,
                onValueChange = viewModel::onDescriptionChange,
                placeholder = "添加描述",
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
            )

            Spacer(Modifier.height(AppSpacing.md))

            // ===== 步骤（子清单）=====
            TaskSectionTitle(
                title = "步骤",
                trailing = state.subTaskProgress.label.takeIf { state.subTaskProgress.total > 0 },
            )
            // 完成度细进度条（滴答的步骤进度）
            if (state.subTaskProgress.total > 0) {
                ThinProgressBar(
                    progress = state.subTaskProgress.fraction,
                    modifier = Modifier.padding(
                        horizontal = AppSpacing.lg,
                        vertical = AppSpacing.xs,
                    ),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.lg),
            ) {
                TaskPlainTextField(
                    value = state.newSubTaskInput,
                    onValueChange = viewModel::onNewSubTaskInputChange,
                    placeholder = "添加步骤",
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = viewModel::addSubTask,
                    enabled = state.newSubTaskInput.isNotBlank(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "添加步骤")
                }
            }
            if (state.subTasks.isEmpty()) {
                Text(
                    text = "还没有步骤",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(
                        horizontal = AppSpacing.lg,
                        vertical = AppSpacing.xs,
                    ),
                )
            } else {
                state.subTasks.forEach { item ->
                    SubTaskRow(
                        item = item,
                        onToggle = { viewModel.toggleSubTaskComplete(item.id) },
                        onDelete = { viewModel.deleteSubTask(item.id) },
                    )
                }
            }

            Spacer(Modifier.height(AppSpacing.xl))
        }
    }

    // ===== 截止日期 + 时间（Phase 33：能选到具体时刻了）=====
    // 老的 DatePickerDialog 只有日期，而且存的是 UTC 零点 —— 时刻这一维根本没有。
    if (state.showDatePicker) {
        DateTimePickerSheet(
            initialMillis = state.dueDate,
            title = "设置截止时间",
            subtitle = "选择截止的日期与时间",
            clearLabel = "清除",
            onConfirm = { viewModel.onDateSelected(it) },
            onDismiss = viewModel::toggleDatePicker,
        )
    }

    // ===== CategoryPickerSheet =====
    if (state.showCategorySheet) {
        CategoryPickerSheet(
            currentCategoryName = state.category,
            categories = state.categoryChips,
            onSelect = { viewModel.onCategoryChange(it) },
            // Phase 33：用户可以直接新建分类
            onCreate = { viewModel.onCategoryCreate(it) },
            // Phase 34：分类管理入口（新建 / 改名 / 删除 / 改色）
            onManage = { viewModel.showCategoryManageSheet() },
            onDismiss = viewModel::toggleCategorySheet,
        )
    }

    // ===== Phase 34：分类管理 sheet =====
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

    // ===== TaskListPickerSheet（Phase 33）=====
    if (state.showListPicker) {
        TaskListPickerSheet(
            currentListId = state.listId,
            lists = state.taskLists,
            onSelect = { viewModel.onListChange(it) },
            onDismiss = viewModel::toggleListPicker,
        )
    }

    // ===== RepeatRulePickerSheet =====
    if (state.showRepeatRuleSheet) {
        RepeatRulePickerSheet(
            current = state.repeatRule,
            onConfirm = { viewModel.onRepeatRuleChange(it) },
            onDismiss = viewModel::toggleRepeatRuleSheet,
        )
    }

    // ===== ReminderTimePickerSheet =====
    if (state.showReminderPicker) {
        ReminderTimePickerSheet(
            initialMillis = state.reminderTime,
            onConfirm = { viewModel.onReminderChange(it) },
            onDismiss = viewModel::toggleReminderPicker,
        )
    }

    // ===== 日程起止时间 picker（Phase 33）=====
    if (state.showStartPicker) {
        DateTimePickerSheet(
            initialMillis = state.startAt,
            title = "设置开始时间",
            subtitle = "选择日程开始的日期与时间",
            clearLabel = "清除",
            onConfirm = { viewModel.onStartAtChange(it) },
            onDismiss = viewModel::toggleStartPicker,
        )
    }
    if (state.showEndPicker) {
        DateTimePickerSheet(
            // 还没设结束时间时以开始时间为初值，省得用户再翻一遍日历
            initialMillis = state.endAt ?: state.startAt,
            title = "设置结束时间",
            subtitle = "选择日程结束的日期与时间",
            clearLabel = "清除",
            onConfirm = { viewModel.onEndAtChange(it) },
            onDismiss = viewModel::toggleEndPicker,
        )
    }
}

@Composable
private fun SubTaskRow(
    item: Task,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        androidx.compose.material3.Checkbox(
            checked = item.isCompleted,
            onCheckedChange = { onToggle() },
        )
        Text(
            text = item.title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            textDecoration = if (item.isCompleted) TextDecoration.LineThrough else null,
            color = if (item.isCompleted)
                MaterialTheme.colorScheme.onSurfaceVariant
            else
                MaterialTheme.colorScheme.onSurface,
        )
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = "删除",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider()
}

/**
 * Phase 8 Sub-step 8：节假日策略 RadioButton 组（4 选 1）。
 *
 * - 仅当 [enabled] == true 时（即任务是重复任务），控件可点击
 * - 整体非重复任务时仍渲染控件,但 alpha 偏低 + onChange 不响应,保证"已存在的策略字段"用户能看见
 */
@Composable
private fun HolidayStrategyPicker(
    current: HolidayStrategy,
    enabled: Boolean,
    onChange: (HolidayStrategy) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Text(
            text = "遇到节假日",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (enabled) {
                "重复任务在法定节假日当天的提醒方式"
            } else {
                "非重复任务不生效,设置仅作保留"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        HolidayStrategy.entries.forEach { strategy ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { onChange(strategy) }
                    .padding(vertical = 4.dp),
            ) {
                RadioButton(
                    selected = current == strategy,
                    onClick = if (enabled) ({ onChange(strategy) }) else null,
                    enabled = enabled,
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = holidayStrategyLabel(strategy),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * HolidayStrategy 显示文案（与 [TaskEditUiState.holidayStrategyLabel] 等价，
 * 拆出独立函数便于复用与单测）。
 */
private fun holidayStrategyLabel(strategy: HolidayStrategy): String = when (strategy) {
    HolidayStrategy.SKIP -> "跳过本次提醒"
    HolidayStrategy.ADVANCE -> "提前到上一个工作日"
    HolidayStrategy.POSTPONE -> "推迟到下一个工作日"
    HolidayStrategy.KEEP_NORMAL -> "照常提醒(不休假)"
}
