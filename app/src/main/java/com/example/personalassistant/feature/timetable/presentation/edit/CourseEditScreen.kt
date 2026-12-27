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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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

    var editingSessionKey by remember { mutableStateOf<Long?>(null) }
    var editingField by remember { mutableStateOf<CourseEditField?>(null) }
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
                actions = {
                    if (state.isEdit) {
                        IconButton(onClick = viewModel::delete) {
                            Icon(Icons.Rounded.Delete, contentDescription = "删除")
                        }
                    }
                },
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
                title = "教师",
                value = state.teacher.ifBlank { "未设置" },
                icon = Icons.Rounded.Person,
                valueMuted = state.teacher.isBlank(),
                onClick = { editingField = CourseEditField.TEACHER },
            )
            CoursePropertyRow(
                title = "地点",
                value = state.location.ifBlank { "未设置" },
                icon = Icons.Rounded.LocationOn,
                valueMuted = state.location.isBlank(),
                onClick = { editingField = CourseEditField.LOCATION },
            )
            CoursePropertyRow(
                title = "学分",
                value = state.creditText.ifBlank { "未设置" },
                icon = Icons.Rounded.Star,
                valueMuted = state.creditText.isBlank(),
                onClick = { editingField = CourseEditField.CREDIT },
            )
            CoursePropertyRow(
                title = "颜色",
                value = "色板 ${state.colorIndex + 1}",
                icon = Icons.Rounded.Palette,
                onClick = { showColorPicker = true },
            )

            SectionCaption("上课时间")
            state.sessions.forEach { session ->
                val key = session.localKey
                CoursePropertyRow(
                    title = sessionPeriodSummary(session, state.availableTimeSlots),
                    value = session.resolvedWeeks(state.weeks)
                        ?.takeIf { it.isNotBlank() } ?: "全学期",
                    icon = Icons.Rounded.Schedule,
                    onClick = { editingSessionKey = key },
                )
                session.errorMessage?.let {
                    InlineError(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
            CourseAddTimeRow(onClick = viewModel::addSession)

            SectionCaption("其他设置")
            CoursePropertyRow(
                title = "默认周次",
                value = state.weeks.ifBlank { "全学期" },
                icon = Icons.Rounded.CalendarMonth,
                valueMuted = state.weeks.isBlank(),
                onClick = { editingField = CourseEditField.WEEKS },
            )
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

            Spacer(Modifier.height(24.dp))
        }
    }

    // 点击「上课时间」属性行后，在底部面板里编辑该课时的完整字段。
    val editingSession = state.sessions.firstOrNull { it.localKey == editingSessionKey }
    if (editingSession != null) {
        val editingIndex = state.sessions.indexOf(editingSession)
        ModalBottomSheet(
            onDismissRequest = { editingSessionKey = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
            ) {
                SessionBlock(
                    index = editingIndex,
                    session = editingSession,
                    schedule = state.availableTimeSlots,
                    accent = accent,
                    courseWeeks = state.weeks,
                    courseTeacher = state.teacher,
                    courseLocation = state.location,
                    canDelete = state.sessions.size > 1,
                    onPickPeriod = { viewModel.openPeriodPicker(editingSession.localKey) },
                    onPickWeeks = { viewModel.openWeeksPicker(editingSession.localKey) },
                    onClearWeeks = { viewModel.clearSessionWeeks(editingSession.localKey) },
                    onTeacherChange = { viewModel.updateSessionTeacher(editingSession.localKey, it) },
                    onLocationChange = { viewModel.updateSessionLocation(editingSession.localKey, it) },
                    onStartChange = { viewModel.updateSessionStartMinutes(editingSession.localKey, it) },
                    onEndChange = { viewModel.updateSessionEndMinutes(editingSession.localKey, it) },
                    onToggleAdvanced = { viewModel.toggleSessionExpanded(editingSession.localKey) },
                    onDelete = { viewModel.removeSession(editingSession.localKey) },
                )
            }
        }
    } else if (editingSessionKey != null) {
        LaunchedEffect(editingSessionKey) { editingSessionKey = null }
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
        AlertDialog(
            onDismissRequest = { showColorPicker = false },
            title = { Text("选择颜色") },
            text = {
                ColorPaletteRow(
                    selected = state.colorIndex,
                    onSelect = { index ->
                        viewModel.updateColorIndex(index)
                        showColorPicker = false
                    },
                )
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showColorPicker = false }) { Text("取消") }
            },
        )
    }

    if (showReminderDialog) {
        var draftReminder by remember(state.reminderMinutes) {
            mutableStateOf(state.reminderMinutes)
        }
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            title = { Text("课前提醒") },
            text = {
                Column {
                    Text(if (draftReminder == 0) "不提醒" else "提前 $draftReminder 分钟")
                    Slider(
                        value = draftReminder.toFloat(),
                        onValueChange = { draftReminder = it.toInt() },
                        valueRange = 0f..60f,
                        steps = 11,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateReminderMinutes(draftReminder)
                        showReminderDialog = false
                    },
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showReminderDialog = false }) { Text("取消") }
            },
        )
    }

    editingField?.let { field ->
        val spec = when (field) {
            CourseEditField.TEACHER -> CourseFieldDialogSpec(
                title = "编辑教师", label = "教师", initial = state.teacher, numeric = false,
                onConfirm = viewModel::updateTeacher,
            )
            CourseEditField.LOCATION -> CourseFieldDialogSpec(
                title = "编辑地点", label = "地点", initial = state.location, numeric = false,
                onConfirm = viewModel::updateLocation,
            )
            CourseEditField.CREDIT -> CourseFieldDialogSpec(
                title = "编辑学分", label = "学分", initial = state.creditText, numeric = true,
                onConfirm = viewModel::updateCreditText,
            )
            CourseEditField.WEEKS -> CourseFieldDialogSpec(
                title = "默认周次", label = "如 1-16，留空表示全学期", initial = state.weeks, numeric = false,
                onConfirm = viewModel::updateWeeks,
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
                // 初始值用**回落后**的那份 —— 课时没单独设置时显示的就是课程级的那份
                initialWeeks = WeeksRule.decode(session.resolvedWeeks(state.weeks)),
                onDismiss = viewModel::closeWeeksPicker,
                onConfirm = { weeks -> viewModel.confirmWeeksPicker(weeks) },
            )
        }
    }

    // ====== 时间冲突：「仍然保存」确认框 ======
    //
    // 只有**时间冲突**才弹这个框；普通校验错误（名称为空、课时时间非法）
    // 仍然是就近显示的行内错误，不打扰用户。
    state.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissConflict() },
            title = { Text("时间冲突") },
            text = {
                Column {
                    Text(
                        text = conflict.summary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "仍然保存会把冲突的课程一起写进课表。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.save(force = true) }) {
                    Text("仍然保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissConflict() }) {
                    Text("取消")
                }
            },
        )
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
    accent: Color,
    courseWeeks: String,
    courseTeacher: String,
    courseLocation: String,
    canDelete: Boolean,
    onPickPeriod: () -> Unit,
    onPickWeeks: () -> Unit,
    onClearWeeks: () -> Unit,
    onTeacherChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onStartChange: (Int) -> Unit,
    onEndChange: (Int) -> Unit,
    onToggleAdvanced: () -> Unit,
    onDelete: () -> Unit,
) {
    val dayLabel = DateUtils.weekdayLabel(session.dayOfWeek)

    // 「节数」行的显示：命中节次就写「第1-2节」，没命中就退回纯时间
    val startPeriod = schedule.periods.firstOrNull { it.startMinutes == session.startMinutes }
    val endPeriod = schedule.periods.firstOrNull { it.endMinutes == session.endMinutes }
    val periodText = when {
        startPeriod != null && endPeriod != null && startPeriod.index != endPeriod.index ->
            "$dayLabel 第${startPeriod.index}-${endPeriod.index}节"
        startPeriod != null -> "$dayLabel 第${startPeriod.index}节"
        else -> "$dayLabel ${DateUtils.formatMinutesOfDay(session.startMinutes)}-" +
            DateUtils.formatMinutesOfDay(session.endMinutes)
    }

    // 「周数」行的显示：回落后的那份（课时自己的 → 课程级的）
    val effectiveWeeks = session.resolvedWeeks(courseWeeks)
    val weeksText = effectiveWeeks?.takeIf { it.isNotBlank() } ?: "全学期"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 课程色圆点
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "上课时间 ${index + 1}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDelete, enabled = canDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "删除这个上课时间")
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        // ====== 周数（课时级；没单独设就跟着课程默认）======
        SettingRow(
            label = "周数",
            value = weeksText,
            onClick = onPickWeeks,
            // 课时自己设过周次 → 给一个「回到课程默认」的小按钮
            onClear = if (session.weeks != null) onClearWeeks else null,
        )

        // ====== 节数（星期 + 第几节）======
        SettingRow(
            label = "节数",
            value = periodText,
            onClick = onPickPeriod,
        )

        // ====== 教室 ======
        SettingInputRow(
            label = "教室",
            value = session.location,
            placeholder = courseLocation.ifBlank { "留空 = 用课程默认" },
            onValueChange = onLocationChange,
        )

        // ====== 老师 ======
        SettingInputRow(
            label = "老师",
            value = session.teacher,
            placeholder = courseTeacher.ifBlank { "留空 = 用课程默认" },
            onValueChange = onTeacherChange,
        )

        // ====== 精确时间（折叠）======
        // 节次表覆盖不到「临时调课」这类场景，留一个精确到分钟的入口
        Spacer(Modifier.height(4.dp))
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

        if (session.expanded) {
            Spacer(Modifier.height(4.dp))

            // 只剩「精确到分钟」这一种入口。
            //
            // 选节次统一走上面的「节数」弹窗（滚轮式）—— 两处入口曾经互相打架：
            // 在这里改开始节、结束节还停在旧值 → 时间反了 → 保存按钮直接变灰，
            // 用户看着就是「节数用不了」。
            TimeRow(label = "开始", minutes = session.startMinutes, onMinutesChange = onStartChange)
            TimeRow(label = "结束", minutes = session.endMinutes, onMinutesChange = onEndChange)
        }

        // 这一行自己的错误（冲突 / 时间非法）—— 就近显示在行内
        session.errorMessage?.let {
            Spacer(Modifier.height(4.dp))
            InlineError(it)
        }
    }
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
 * v3 的课程名输入行：大号 22sp 文字 + 底部细线，不套卡片。
 */
@Composable
private fun CourseNameCard(
    name: String,
    isError: Boolean,
    onNameChange: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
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
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(vertical = 14.dp),
        )
        HorizontalDivider(thickness = 1.dp, color = LocalAppSurfaces.current.divider)
    }
}

private enum class CourseEditField {
    TEACHER, LOCATION, CREDIT, WEEKS, NOTE, GRADE_POINT, SCORE,
}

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

private fun sessionPeriodSummary(
    session: SessionEditState,
    schedule: TimeSlotSchedule,
): String {
    val day = DateUtils.weekdayLabel(session.dayOfWeek)
    val start = schedule.periods.firstOrNull { it.startMinutes == session.startMinutes }
    val end = schedule.periods.firstOrNull { it.endMinutes == session.endMinutes }
    return when {
        start != null && end != null && start.index != end.index ->
            "$day 第 ${start.index}–${end.index} 节"
        start != null -> "$day 第 ${start.index} 节"
        else -> "$day ${DateUtils.formatMinutesOfDay(session.startMinutes)}–" +
            DateUtils.formatMinutesOfDay(session.endMinutes)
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
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(56.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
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
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 一行「标签 + 输入框」—— 用来直接改文本的字段（教室 / 老师）
 *
 * 没有选择器的字段用这个：直接打字比「点开一个弹窗再打字」快。
 *
 * @param placeholder 提示语 —— 一般写成「留空 = 用课程默认」，
 *   告诉用户**留空**意味着什么（回落课程级的值）
 */
@Composable
private fun SettingInputRow(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(56.dp),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ColorPaletteRow(selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CoursePalette.forEachIndexed { index, color ->
            val isSelected = selected == index
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(index) }
            )
        }
    }
}
