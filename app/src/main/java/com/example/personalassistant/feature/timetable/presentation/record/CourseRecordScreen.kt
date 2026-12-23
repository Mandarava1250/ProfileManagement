package com.example.personalassistant.feature.timetable.presentation.record

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.R
import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.core.ui.components.EmptyState
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 成绩记录页（Phase 30）
 *
 * 一门课的**全部**成绩：期初 / 期中 / 期末 / 补考，每条带自己的分数、学分快照与记录时间。
 *
 * 页面结构（自上而下）：
 * 1. **初学 vs 现有对比卡片** —— 有几条记录就显示什么状态，不糊弄
 * 2. **记录列表** —— 按 `recordedAt` 倒序，最新的在最上
 *
 * @param courseId 课程 id（来自导航参数）
 * @param onBack 返回
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseRecordScreen(
    courseId: Long,
    onBack: () -> Unit,
    viewModel: CourseRecordViewModel = hiltViewModel(),
) {
    LaunchedEffect(courseId) { viewModel.initialize(courseId) }

    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // 日期 / 时间选择器与编辑弹窗**平级**渲染 ——
    // Material3 的 DatePickerDialog 自己开一个 Dialog 窗口，嵌在 AlertDialog 里会出现两层遮罩互相打架。
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text(stringResource(R.string.course_record_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = viewModel::openCreate) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.course_record_add))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            ComparisonCard(
                state = state.comparison,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            state.errorMessage?.let { msg ->
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (state.records.isEmpty()) {
                EmptyState(
                    illustration = R.drawable.ic_empty_timetable,
                    title = stringResource(R.string.course_record_empty_title),
                    description = stringResource(R.string.course_record_empty_desc),
                    action = {
                        Button(onClick = viewModel::openCreate) {
                            Text(stringResource(R.string.course_record_add))
                        }
                    },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.records, key = { it.id }) { record ->
                        RecordRow(
                            record = record,
                            onClick = { viewModel.openEdit(record) },
                            onDelete = { viewModel.requestDelete(record) },
                        )
                    }
                }
            }
        }
    }

    // ===== 编辑器 =====
    state.editor?.let { editor ->
        CourseRecordEditorDialog(
            editor = editor,
            gpaRule = state.gpaRule,
            onScoreChange = viewModel::updateScoreText,
            onCreditChange = viewModel::updateCreditText,
            onTypeChange = viewModel::updateType,
            onRecordedAtChange = viewModel::updateRecordedAt,
            onNoteChange = viewModel::updateNote,
            onPickDate = { showDatePicker = true },
            onPickTime = { showTimePicker = true },
            onConfirm = viewModel::save,
            onDismiss = viewModel::dismissEditor,
        )
    }

    // ===== 日期选择器 =====
    if (showDatePicker) {
        val current = state.editor?.recordedAt ?: System.currentTimeMillis()
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = current.toPickerMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = datePickerState.selectedDateMillis
                        if (picked != null) {
                            // 只换日期，保留原来的时刻（时分）
                            val time = Instant.ofEpochMilli(current)
                                .atZone(ZoneId.systemDefault())
                                .toLocalTime()
                            viewModel.updateRecordedAt(
                                composeRecordedAt(picked.toLocalDate(), time.hour, time.minute),
                            )
                        }
                        showDatePicker = false
                    },
                ) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    // ===== 时间选择器 =====
    if (showTimePicker) {
        val current = state.editor?.recordedAt ?: System.currentTimeMillis()
        val localTime = Instant.ofEpochMilli(current).atZone(ZoneId.systemDefault()).toLocalTime()
        val timePickerState = rememberTimePickerState(
            initialHour = localTime.hour,
            initialMinute = localTime.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.course_record_field_time)) },
            text = {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val date = Instant.ofEpochMilli(current)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                        viewModel.updateRecordedAt(
                            composeRecordedAt(date, timePickerState.hour, timePickerState.minute),
                        )
                        showTimePicker = false
                    },
                ) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // ===== 删除确认 =====
    state.pendingDelete?.let {
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text(stringResource(R.string.course_record_delete_confirm_title)) },
            text = { Text(stringResource(R.string.course_record_delete_confirm_desc)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDelete) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

/**
 * 「初学 vs 现有」对比卡片
 *
 * 三种状态各有各的中文文案：
 * - 没有记录 → 「还没有成绩记录」
 * - 只有一条 → 「只有一条记录，再记一次才能对比」（**不是**「进退步 0」）
 * - 至少两条 → 初学 / 现有两个值 + 分数差 + 绩点差
 *
 * 差值**带符号**显示：退步就是负数，如实呈现，不粉饰成「进步」。
 */
@Composable
private fun ComparisonCard(
    state: CourseRecordComparisonState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                color = LocalAppSurfaces.current.paper,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.course_record_compare_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))

        when (state) {
            CourseRecordComparisonState.NoRecord -> {
                Text(
                    text = stringResource(R.string.course_record_compare_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            CourseRecordComparisonState.SingleRecord -> {
                Text(
                    text = stringResource(R.string.course_record_compare_single),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is CourseRecordComparisonState.Comparable -> {
                val c = state.comparison
                CompareRow(
                    label = stringResource(R.string.course_record_compare_initial_label),
                    value = stringResource(
                        R.string.course_record_compare_score_pair,
                        formatDecimal(c.initial.score),
                        formatDecimal(c.current.score),
                    ),
                )
                CompareRow(
                    label = stringResource(R.string.course_record_compare_current_label),
                    value = stringResource(
                        R.string.course_record_compare_grade_point_pair,
                        stringResource(R.string.course_record_grade_point_value, c.initialGradePoint),
                        stringResource(R.string.course_record_grade_point_value, c.currentGradePoint),
                    ),
                )
                Spacer(Modifier.height(4.dp))
                CompareRow(
                    label = stringResource(R.string.course_record_compare_score_diff),
                    value = formatSignedDiff(c.scoreDiff),
                )
                CompareRow(
                    label = stringResource(R.string.course_record_compare_grade_point_diff),
                    value = formatSignedDiff(c.gradePointDiff),
                )
            }
        }
    }
}

/** 对比卡片里的一行「标签 → 值」 */
@Composable
private fun CompareRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 一条成绩记录
 *
 * 整行可点 = 修改；右侧「删除」是文字按钮（不是垃圾桶图标）——
 * 图标太小点不准，而这里删的是**不可恢复**的数据，值得多一次确认。
 */
@Composable
private fun RecordRow(
    record: CourseRecord,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = LocalAppSurfaces.current.paper,
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(record.type.labelRes()),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.course_record_score_value, formatDecimal(record.score)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.course_record_field_credit) + " " + formatDecimal(record.credit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete) {
                Text(
                    text = stringResource(R.string.action_delete),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = DateUtils.formatDateTime(record.recordedAt),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        record.note?.takeIf { it.isNotBlank() }?.let { note ->
            Spacer(Modifier.height(2.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 成绩记录编辑器（新增 / 修改共用）
 *
 * 字段：分数 / 学分 / 类型 / 记录时间 / 备注。
 * 分数与学分的错误**就近显示**在输入框下（不是堆在页面底部）。
 */
@Composable
private fun CourseRecordEditorDialog(
    editor: CourseRecordEditorState,
    gpaRule: GpaRule,
    onScoreChange: (String) -> Unit,
    onCreditChange: (String) -> Unit,
    onTypeChange: (CourseRecordType) -> Unit,
    onRecordedAtChange: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val scoreValue = editor.scoreText.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (editor.isEditing) {
                        R.string.course_record_edit_title
                    } else {
                        R.string.course_record_create_title
                    },
                ),
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = editor.scoreText,
                    onValueChange = onScoreChange,
                    label = { Text(stringResource(R.string.course_record_field_score)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                    isError = editor.scoreError != null,
                    supportingText = editor.scoreError?.let { res ->
                        { Text(stringResource(res), color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                scoreValue?.let { score ->
                    Text(
                        "按当前规则：${formatDecimal(score)} 分 → ${formatDecimal(gpaRule.scoreToGradePoint(score))} 绩点",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = editor.creditText,
                    onValueChange = onCreditChange,
                    label = { Text(stringResource(R.string.course_record_field_credit)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    isError = editor.creditError != null,
                    supportingText = editor.creditError?.let { res ->
                        { Text(stringResource(res), color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.course_record_field_type),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CourseRecordType.entries.toList()) { type ->
                        FilterChip(
                            selected = editor.type == type,
                            onClick = { onTypeChange(type) },
                            label = { Text(stringResource(type.labelRes())) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.course_record_field_time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = DateUtils.formatDateTime(editor.recordedAt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row {
                    TextButton(onClick = onPickDate) {
                        Text(stringResource(R.string.course_record_pick_date))
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onPickTime) {
                        Text(stringResource(R.string.course_record_pick_time))
                    }
                }
                OutlinedTextField(
                    value = editor.note,
                    onValueChange = onNoteChange,
                    label = { Text(stringResource(R.string.course_record_field_note)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * 类型 → 文案资源
 *
 * `type` 可以是 `null`（`CourseRecordType.fromStorage` 认不出的历史数据），
 * 这时显示「未知类型」而不是空白 —— 空白会让人以为页面没加载出来。
 */
private fun CourseRecordType?.labelRes(): Int = when (this) {
    CourseRecordType.INITIAL -> R.string.course_record_type_initial
    CourseRecordType.MIDTERM -> R.string.course_record_type_midterm
    CourseRecordType.FINAL -> R.string.course_record_type_final
    CourseRecordType.MAKEUP -> R.string.course_record_type_makeup
    null -> R.string.course_record_type_unknown
}

/** 本地日期 + 时分 → 毫秒时间戳（本地时区） */
private fun composeRecordedAt(date: LocalDate, hour: Int, minute: Int): Long =
    date.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** 毫秒时间戳 → DatePicker 用的「UTC 午夜」毫秒 */
private fun Long.toPickerMillis(): Long =
    Instant.ofEpochMilli(this)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()

/** DatePicker 返回的「UTC 午夜」毫秒 → 本地日期 */
private fun Long.toLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
