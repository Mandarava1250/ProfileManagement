package com.example.personalassistant.feature.timetable.presentation.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.core.ui.components.ClockTimePickerDialog
import com.example.personalassistant.core.ui.components.SectionCaption
import com.example.personalassistant.core.ui.theme.AppSectionTitle
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.ui.theme.CoursePalette
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.timetable.domain.model.Period
import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.presentation.edit.components.WeekPeriodPickerDialog
import com.example.personalassistant.feature.timetable.presentation.edit.components.WeekRangePickerDialog
import java.time.LocalTime
import java.time.ZoneId

/**
 * 课程编辑页：新增或编辑**整门课**（Phase 28：一门课 = 课程本体 + N 个课时）
 *
 * - route 参数 timetable/edit/{courseId}；-1L 表示新增
 * - 保存成功或删除成功会自动 popBackStack
 * - **时间下沉到课时列表**：每门课有 N 个课时，每个课时可独立增 / 删 / 改
 *   - 折叠态：`● 周一 08:00-09:40 第1节 🗑`（左边一条 3dp 课程色竖条）
 *   - 展开态：星期 chip + 时段模式切换 + 起止输入 + 该行自己的错误
 * - 错误**就近显示**：名称的错误在名称下面，课时的错误在那一行里
 * - **时间冲突**另外弹确认框（「取消」/「仍然保存」）—— 见 [CourseTimeConflict]
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditScreen(
    courseId: Long,
    onBack: () -> Unit,
    // Phase 30：打开这门课的成绩记录页（独立 route，这里只给一个回调）
    onOpenRecords: (Long) -> Unit = {},
    viewModel: CourseEditViewModel = hiltViewModel(),
) {
    LaunchedEffect(courseId) { viewModel.initialize(courseId) }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()

    LaunchedEffect(saved, deleted) {
        if (saved || deleted) onBack()
    }

    val accent = CoursePalette[state.colorIndex.coerceIn(0, CoursePalette.lastIndex)]

    var editingField by remember { mutableStateOf<CourseEditField?>(null) }
    var editingSessionField by remember { mutableStateOf<EditSessionField?>(null) }
    var showSemesterPicker by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    var showReminderDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text(if (state.isEdit) stringResource(R.string.course_edit_title) else stringResource(R.string.course_new_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {},
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            // 课程名：v3 的大号输入行，不再套卡片和颜色圆点。
            CourseNameCard(
                name = state.name,
                isError = state.nameError != null,
                onNameChange = viewModel::updateName,
                accent = accent,
                onColorClick = { showColorPicker = true },
            )

            // 名称的错误就近显示（不在页面底部堆）
            state.nameError?.let {
                Spacer(Modifier.height(4.dp))
                InlineError(it)
            }

            SectionCaption("基本信息")
            CoursePropertyRow(
                title = "学期",
                value = state.semester.ifBlank { "未选择" },
                icon = Icons.Rounded.School,
                valueMuted = state.semester.isBlank(),
                onClick = { showSemesterPicker = true },
            )
            if (state.availableSemesters.isEmpty() && !state.isEdit) {
                Text(
                    text = "还没有学期，请先到课表页创建一个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            CoursePropertyRow(
                title = "默认教师",
                value = state.teacher.ifBlank { "必填" },
                icon = Icons.Rounded.Person,
                valueMuted = state.teacher.isBlank(),
                onClick = { editingField = CourseEditField.TEACHER },
            )
            CoursePropertyRow(
                title = "学分",
                value = state.creditText.ifBlank { "未设置" },
                icon = Icons.Rounded.Star,
                valueMuted = state.creditText.isBlank(),
                onClick = { editingField = CourseEditField.CREDIT },
            )
            SectionCaption("上课时间")
            state.sessions.forEachIndexed { index, session ->
                SessionBlock(
                    index = index,
                    session = session,
                    schedule = state.availableTimeSlots,
                    courseTeacher = state.teacher,
                    canDelete = state.sessions.size > 1,
                    onPickWeeks = { viewModel.openWeeksPicker(session.localKey) },
                    onPickPeriod = { viewModel.openPeriodPicker(session.localKey) },
                    onEditLocation = {
                        editingSessionField = EditSessionField(session.localKey, SessionEditField.LOCATION)
                    },
                    onEditTeacher = {
                        editingSessionField = EditSessionField(session.localKey, SessionEditField.TEACHER)
                    },
                    onClearTeacher = { viewModel.clearSessionTeacher(session.localKey) },
                    onStartChange = { viewModel.updateSessionStartMinutes(session.localKey, it) },
                    onEndChange = { viewModel.updateSessionEndMinutes(session.localKey, it) },
                    onToggleAdvanced = { viewModel.toggleSessionExpanded(session.localKey) },
                    onDelete = { viewModel.removeSession(session.localKey) },
                )
                Spacer(Modifier.height(12.dp))
            }
            CourseAddTimeRow(onClick = viewModel::addSession)

            SectionCaption("其他设置")
            CoursePropertyRow(
                title = "课前提醒",
                value = if (state.reminderMinutes == 0) "不提醒" else "${state.reminderMinutes} 分钟",
                icon = Icons.Rounded.NotificationsActive,
                valueMuted = state.reminderMinutes == 0,
                onClick = { showReminderDialog = true },
            )
            CoursePropertyRow(
                title = "备注",
                value = state.note.ifBlank { "未设置" },
                icon = Icons.Rounded.Notes,
                valueMuted = state.note.isBlank(),
                onClick = { editingField = CourseEditField.NOTE },
            )

            SectionCaption("成绩")
            CoursePropertyRow(
                title = "绩点",
                value = state.gradePointText.ifBlank { "未设置" },
                icon = Icons.Rounded.Star,
                valueMuted = state.gradePointText.isBlank(),
                onClick = { editingField = CourseEditField.GRADE_POINT },
            )
            val scoreValue = state.scoreText.ifBlank { "未设置" } +
                state.gradePointFromScore?.let { gp -> " · 折算 %.1f 绩点".format(gp) }.orEmpty()
            CoursePropertyRow(
                title = "百分制分数",
                value = scoreValue,
                icon = Icons.Rounded.Notes,
                valueMuted = state.scoreText.isBlank(),
                onClick = { editingField = CourseEditField.SCORE },
            )
            if (state.isEdit) {
                CoursePropertyRow(
                    title = stringResource(R.string.course_record_entry),
                    value = "查看 / 录入",
                    icon = Icons.Rounded.Notes,
                    onClick = { onOpenRecords(state.id) },
                )
            }

            state.errorMessage?.let { msg ->
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { viewModel.save() },
                enabled = state.isValid && !state.isSaving,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(44.dp),
            ) {
                Text("保存", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }

            if (state.isEdit) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = viewModel::delete,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("删除课程", color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showSemesterPicker) {
        AlertDialog(
            onDismissRequest = { showSemesterPicker = false },
            title = { Text("选择学期") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    state.availableSemesters.forEach { name ->
                        TextButton(
                            onClick = {
                                viewModel.updateSemester(name)
                                showSemesterPicker = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = name,
                                color = if (name == state.semester) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (name == state.semester) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "当前学期",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSemesterPicker = false }) { Text("取消") }
            },
        )
    }

    if (showColorPicker) {
        var draftColor by remember(state.colorIndex) { mutableStateOf(state.colorIndex) }
        ModalBottomSheet(
            onDismissRequest = { showColorPicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = "课程颜色",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(12.dp))
                ColorPaletteRow(
                    selected = draftColor,
                    onSelect = { draftColor = it },
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { showColorPicker = false }) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            viewModel.updateColorIndex(draftColor)
                            showColorPicker = false
                        },
                    ) { Text("确定") }
                }
            }
        }
    }

    if (showReminderDialog) {
        var draftReminder by remember(state.reminderMinutes) {
            mutableStateOf(state.reminderMinutes)
        }
        val presets = listOf(0 to "不提醒", 5 to "提前 5 分钟", 15 to "提前 15 分钟", 30 to "提前 30 分钟", 60 to "提前 1 小时")
        ModalBottomSheet(
            onDismissRequest = { showReminderDialog = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(text = "课前提醒", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                presets.forEach { (minutes, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { draftReminder = minutes }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, modifier = Modifier.weight(1f))
                        if (draftReminder == minutes) {
                            Icon(Icons.Rounded.Check, contentDescription = "已选择")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (draftReminder == 0) "不提醒" else "自定义：提前 $draftReminder 分钟",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = draftReminder.toFloat().coerceIn(0f, 60f),
                    onValueChange = { draftReminder = it.toInt() },
                    valueRange = 0f..60f,
                    steps = 11,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { showReminderDialog = false }) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            viewModel.updateReminderMinutes(draftReminder)
                            showReminderDialog = false
                        },
                    ) { Text("确定") }
                }
            }
        }
    }

    editingField?.let { field ->
        val spec = when (field) {
            CourseEditField.TEACHER -> CourseFieldDialogSpec(
                title = "编辑默认教师", label = "教师（必填）", initial = state.teacher, numeric = false,
                onConfirm = viewModel::updateTeacher,
            )
            CourseEditField.CREDIT -> CourseFieldDialogSpec(
                title = "编辑学分", label = "学分", initial = state.creditText, numeric = true,
                onConfirm = viewModel::updateCreditText,
            )
            CourseEditField.NOTE -> CourseFieldDialogSpec(
                title = "编辑备注", label = "备注", initial = state.note, numeric = false,
                singleLine = false,
                onConfirm = viewModel::updateNote,
            )
            CourseEditField.GRADE_POINT -> CourseFieldDialogSpec(
                title = "编辑绩点",
                label = "绩点 0.0-${state.gpaRule.scaleMax}",
                initial = state.gradePointText,
                numeric = true,
                onConfirm = viewModel::updateGradePointText,
            )
            CourseEditField.SCORE -> CourseFieldDialogSpec(
                title = "编辑百分制分数", label = "分数", initial = state.scoreText, numeric = true,
                onConfirm = viewModel::updateScoreText,
            )
        }
        CourseFieldInputDialog(
            spec = spec,
            onConfirm = { value ->
                spec.onConfirm(value)
                editingField = null
            },
            onDismiss = { editingField = null },
        )
    }

    editingSessionField?.let { target ->
        val session = state.sessions.firstOrNull { it.localKey == target.localKey }
        if (session != null) {
            val spec = when (target.field) {
                SessionEditField.LOCATION -> CourseFieldDialogSpec(
                    title = "编辑教室",
                    label = "教室（必填）",
                    initial = session.location,
                    numeric = false,
                    onConfirm = { value ->
                        viewModel.updateSessionLocation(target.localKey, value.trim())
                    },
                )
                SessionEditField.TEACHER -> CourseFieldDialogSpec(
                    title = "编辑上课时间教师",
                    label = "留空或与默认教师相同表示沿用默认教师",
                    initial = session.resolvedTeacher(state.teacher).ifBlank { "" },
                    numeric = false,
                    onConfirm = { value ->
                        val normalized = value.trim()
                        if (normalized.isBlank() || normalized == state.teacher.trim()) {
                            viewModel.clearSessionTeacher(target.localKey)
                        } else {
                            viewModel.updateSessionTeacher(target.localKey, normalized)
                        }
                    },
                )
            }
            CourseFieldInputDialog(
                spec = spec,
                onConfirm = { value ->
                    spec.onConfirm(value)
                    editingSessionField = null
                },
                onDismiss = { editingSessionField = null },
            )
        }
    }

    // ====== 「节数」选择器 ======
    //
    // 课时可能在这一瞬间被删掉（弹窗开着的时候用户按了删除）——
    // 那就直接关掉弹窗，别回填到一个不存在的行上。
    state.periodPickerFor?.let { key ->
        val session = state.sessions.firstOrNull { it.localKey == key }
        if (session == null) {
            viewModel.closePeriodPicker()
        } else {
            WeekPeriodPickerDialog(
                periods = state.availableTimeSlots.periods,
                initialDayOfWeek = session.dayOfWeek,
                // 初始值按**分钟反查** —— 分钟数才是权威值。
                // 直接拿 index 会出现「外面显示第1-2节、滚轮却停在别处」的对不上。
                initialStartIndex = state.availableTimeSlots.periods
                    .firstOrNull { it.startMinutes == session.startMinutes }
                    ?.index ?: session.startPeriodIndex,
                initialEndIndex = state.availableTimeSlots.periods
                    .firstOrNull { it.endMinutes == session.endMinutes }
                    ?.index ?: session.endPeriodIndex,
                requireExplicitSelection = !session.isConfigured,
                onDismiss = viewModel::closePeriodPicker,
                onConfirm = { day, startIndex, endIndex ->
                    viewModel.confirmPeriodPicker(day, startIndex, endIndex)
                },
            )
        }
    }

    // ====== 「周数」选择器 ======
    state.weeksPickerFor?.let { key ->
        val session = state.sessions.firstOrNull { it.localKey == key }
        if (session == null) {
            viewModel.closeWeeksPicker()
        } else {
            WeekRangePickerDialog(
                maxWeek = state.totalWeeks,
                initialWeeks = WeeksRule.decode(session.weeks),
                onDismiss = viewModel::closeWeeksPicker,
                onConfirm = viewModel::confirmWeeksPicker,
            )
        }
    }
}

/**
 * 一个「上课时间」块（滴答清单式）
 *
 * 结构：
 * - 标题栏：「上课时间 N」+ 右侧删除按钮
 * - 四行：周数 / 节数 / 教室 / 老师
 *   - 周数、节数 → 整行可点，弹选择器（改的是**这个课时**的）
 *   - 教室、老师 → 内联输入框（没有选择器，直接打字最快）
 * - 底部一段可折叠的「精确时间」：精确到分钟的起止时间
 *
 * ## 为什么不再折叠 / 展开
 *
 * 原来是一行摘要 + 点「编辑」才展开 —— 改一门课要点两次、还要横向拖 chip。
 * 滴答清单的做法是**常驻展开**，一屏看全所有字段。
 *
 * 精确时间仍然留着（折叠在底部），因为节次表覆盖不到「临时调课」这种场景。
 *
 * @param index 这个块的序号（0 起）—— 显示成「上课时间 N」
 * @param courseWeeks 课程级的周次（课时没单独设置时回落用）
 * @param courseTeacher 课程级的教师（课时没单独设置时回落用）
 * @param courseLocation 课程级的地点（课时没单独设置时回落用）
 */
@Composable
private fun SessionBlock(
    index: Int,
    session: SessionEditState,
    schedule: TimeSlotSchedule,
    courseTeacher: String,
    canDelete: Boolean,
    onPickWeeks: () -> Unit,
    onPickPeriod: () -> Unit,
    onEditLocation: () -> Unit,
    onEditTeacher: () -> Unit,
    onClearTeacher: () -> Unit,
    onStartChange: (Int) -> Unit,
    onEndChange: (Int) -> Unit,
    onToggleAdvanced: () -> Unit,
    onDelete: () -> Unit,
) {
    val dayLabel = DateUtils.weekdayLabel(session.dayOfWeek)

    // 「节数」行的显示：命中节次就写「第1-2节」，没命中就退回纯时间
    val startPeriod = schedule.periods.firstOrNull { it.startMinutes == session.startMinutes }
    val endPeriod = schedule.periods.firstOrNull { it.endMinutes == session.endMinutes }
    val periodText = if (!session.isConfigured) {
        "请选择星期和节数"
    } else when {
        startPeriod != null && endPeriod != null && startPeriod.index != endPeriod.index ->
            "$dayLabel 第${startPeriod.index}-${endPeriod.index}节"
        startPeriod != null -> "$dayLabel 第${startPeriod.index}节"
        else -> "$dayLabel ${DateUtils.formatMinutesOfDay(session.startMinutes)}-" +
            DateUtils.formatMinutesOfDay(session.endMinutes)
    }

    val weeksText = formatWeeksSummary(session.weeks)
    val teacherText = session.resolvedTeacher(courseTeacher).ifBlank { "必填" }
    val locationText = session.location.ifBlank { "必填" }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(44.dp),
        ) {
            Text(
                text = "上课时间 ${index + 1}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDelete, enabled = canDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "删除这个上课时间")
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            SettingRow(
                label = "周数",
                value = weeksText,
                valueMuted = session.weeks.isNullOrBlank(),
                onClick = onPickWeeks,
            )
            SettingRow(
                label = "节数",
                value = periodText,
                valueMuted = !session.isConfigured,
                onClick = onPickPeriod,
            )
            SettingRow(
                label = "教室",
                value = locationText,
                valueMuted = session.location.isBlank(),
                onClick = onEditLocation,
                showChevron = false,
            )
            SettingRow(
                label = "教师",
                value = teacherText,
                valueMuted = teacherText == "必填",
                onClick = onEditTeacher,
                showChevron = false,
                onClear = if (session.teacher.isNotBlank()) onClearTeacher else null,
            )

            // 节次表覆盖不到临时调课，保留一个折叠的精确时间入口。
            TextButton(
                onClick = onToggleAdvanced,
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(
                    text = if (session.expanded) "收起精确时间" else "精确时间",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (session.expanded && session.isConfigured) {
                Spacer(Modifier.height(4.dp))

                // 分钟数仍是权威值；节数选择器改的是同一份数据。
                TimeRow(label = "开始", minutes = session.startMinutes, onMinutesChange = onStartChange)
                TimeRow(label = "结束", minutes = session.endMinutes, onMinutesChange = onEndChange)
            }

            session.errorMessage?.let {
                InlineError(it, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

/** 将周数规则转成课程编辑卡片里的可读摘要。 */
internal fun formatWeeksSummary(rule: String?): String {
    val weeks = WeeksRule.decode(rule).sorted()
    if (weeks.isEmpty()) return "必填"
    if (weeks == (weeks.first()..weeks.last()).toList()) {
        return if (weeks.size == 1) {
            "第 ${weeks.first()} 周"
        } else {
            "第 ${weeks.first()}–${weeks.last()} 周"
        }
    }
    if (weeks.size > 1 && weeks.all { it % 2 == 0 }) {
        val step = weeks.zipWithNext().all { (a, b) -> b - a == 2 }
        if (step) return "第 ${weeks.first()}–${weeks.last()} 周（双周）"
    }
    if (weeks.all { it % 2 == 1 }) {
        val step = weeks.zipWithNext().all { (a, b) -> b - a == 2 }
        if (step && weeks.size > 1) return "第 ${weeks.first()}–${weeks.last()} 周（单周）"
    }
    return "第 " + weeks.joinToString("、") + " 周"
}


/** 行内错误提示 */
@Composable
private fun InlineError(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier,
    )
}

@Composable
private fun TimeRow(label: String, minutes: Int, onMinutesChange: (Int) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showPicker = true }
            .padding(vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = DateUtils.formatMinutesOfDay(minutes),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    if (showPicker) {
        val safeMinutes = minutes.coerceIn(0, 23 * 60 + 59)
        ClockTimePickerDialog(
            title = if (label == "开始") "开始时间" else "结束时间",
            initial = LocalTime.of(safeMinutes / 60, safeMinutes % 60),
            initialZone = ZoneId.systemDefault(),
            onConfirm = { time, _ ->
                onMinutesChange(time.hour * 60 + time.minute)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
}

/**
 * 课程名输入行：圆角色块可打开颜色选择，课程名直接输入。
 */
@Composable
private fun CourseNameCard(
    name: String,
    isError: Boolean,
    onNameChange: (String) -> Unit,
    accent: Color,
    onColorClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onColorClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        }
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = name,
            onValueChange = onNameChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(
                if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ),
            decorationBox = { innerTextField ->
                Box {
                    if (name.isEmpty()) {
                        Text(
                            text = "课程名称",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    innerTextField()
                }
            },
            modifier = Modifier
                .weight(1f),
        )
    }
}

private enum class CourseEditField {
    TEACHER, CREDIT, NOTE, GRADE_POINT, SCORE,
}

private enum class SessionEditField { LOCATION, TEACHER }

private data class EditSessionField(
    val localKey: Long,
    val field: SessionEditField,
)

private data class CourseFieldDialogSpec(
    val title: String,
    val label: String,
    val initial: String,
    val numeric: Boolean,
    val onConfirm: (String) -> Unit,
    val singleLine: Boolean = true,
)

@Composable
private fun CoursePropertyRow(
    title: String,
    value: String,
    icon: ImageVector,
    onClick: () -> Unit,
    valueMuted: Boolean = false,
) {
    GroupEntryRow(
        title = title,
        value = value,
        valueMuted = valueMuted,
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun CourseAddTimeRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = "添加其他时间",
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun CourseFieldInputDialog(
    spec: CourseFieldDialogSpec,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember(spec.initial) { mutableStateOf(spec.initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(spec.label) },
                singleLine = spec.singleLine,
                keyboardOptions = if (spec.numeric) {
                    KeyboardOptions(keyboardType = KeyboardType.Decimal)
                } else {
                    KeyboardOptions.Default
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 一行「标签 + 值 + 右箭头」—— 点整行触发动作
 *
 * 用在「周数」「节数」这种**有选择器**的字段上。
 *
 * @param onClear 行尾的「清除」按钮（可选）——
 *   用来把课时自己的设置退回课程默认（不是每行都要有）
 */
@Composable
private fun SettingRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    onClear: (() -> Unit)? = null,
    showChevron: Boolean = true,
    valueMuted: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (valueMuted) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        if (onClear != null) {
            IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "回到课程默认",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ColorPaletteRow(selected: Int, onSelect: (Int) -> Unit) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = selected.coerceIn(0, CoursePalette.lastIndex),
    )
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(CoursePalette) { index, color ->
            val isSelected = selected == index
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape,
                        ),
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "已选择颜色 ${index + 1}",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
