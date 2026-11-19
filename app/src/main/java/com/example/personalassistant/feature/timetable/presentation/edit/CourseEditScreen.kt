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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.core.ui.theme.CoursePalette
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.timetable.domain.model.Period
import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.presentation.edit.components.WeekPeriodPickerDialog
import com.example.personalassistant.feature.timetable.presentation.edit.components.WeekRangePickerDialog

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
                    // 删除挪到页面**底部**（滴答清单的惯例）——
                    // 顶栏的 🗑 紧挨着「保存」，太容易误触。
                    IconButton(onClick = { viewModel.save() }, enabled = state.isValid && !state.isSaving) {
                        Icon(Icons.Rounded.Done, contentDescription = "保存")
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // 课程名卡片（滴答清单式）：左边一个颜色圆点，右边是名称
            CourseNameCard(
                name = state.name,
                accent = accent,
                isError = state.nameError != null,
                onNameChange = viewModel::updateName,
            )

            // 名称的错误就近显示（不在页面底部堆）
            state.nameError?.let {
                Spacer(Modifier.height(4.dp))
                InlineError(it)
            }

            Spacer(Modifier.height(8.dp))

            // 颜色紧挨着名称 —— 名字和颜色本来就是同一件事
            ColorPaletteRow(
                selected = state.colorIndex,
                onSelect = viewModel::updateColorIndex,
            )

            Spacer(Modifier.height(16.dp))

            // ====== 上课时间（= 课时列表）======
            Text("上课时间", style = MaterialTheme.typography.titleSmall)

            Spacer(Modifier.height(6.dp))

            // Phase 28 P9：按 **localKey** 定位，不按下标 —— 下标会随删除而错位
            state.sessions.forEachIndexed { index, session ->
                val key = session.localKey
                SessionBlock(
                    index = index,
                    session = session,
                    schedule = state.availableTimeSlots,
                    accent = accent,
                    courseWeeks = state.weeks,
                    courseTeacher = state.teacher,
                    courseLocation = state.location,
                    canDelete = state.sessions.size > 1,
                    onPickPeriod = { viewModel.openPeriodPicker(key) },
                    onPickWeeks = { viewModel.openWeeksPicker(key) },
                    onClearWeeks = { viewModel.clearSessionWeeks(key) },
                    onTeacherChange = { viewModel.updateSessionTeacher(key, it) },
                    onLocationChange = { viewModel.updateSessionLocation(key, it) },
                    onStartChange = { viewModel.updateSessionStartMinutes(key, it) },
                    onEndChange = { viewModel.updateSessionEndMinutes(key, it) },
                    onToggleAdvanced = { viewModel.toggleSessionExpanded(key) },
                    onDelete = { viewModel.removeSession(key) },
                )
                Spacer(Modifier.height(10.dp))
            }

            // ＋ 添加其他时间（放**底部** —— 滴答清单就是这个位置）
            TextButton(
                onClick = viewModel::addSession,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加其他时间")
            }

            Spacer(Modifier.height(12.dp))
            Text("学期", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            if (state.availableSemesters.isEmpty() && !state.isEdit) {
                Text(
                    text = "还没有学期，请先到课表页创建一个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.availableSemesters) { name ->
                        val active = state.semester == name
                        FilterChip(
                            selected = active,
                            onClick = { viewModel.updateSemester(name) },
                            label = { Text(name) },
                            leadingIcon = if (active) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = state.weeks,
                onValueChange = viewModel::updateWeeks,
                label = { Text("默认周次（如 1-16，留空=全学期）") },
                supportingText = { Text("课时没单独设置周次时用它；每个上课时间也能单独设") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(12.dp))
            Text("课前提醒（${state.reminderMinutes} 分钟）", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = state.reminderMinutes.toFloat(),
                onValueChange = { viewModel.updateReminderMinutes(it.toInt()) },
                valueRange = 0f..60f,
                steps = 11,
            )

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = state.note,
                onValueChange = viewModel::updateNote,
                label = { Text("备注") },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(12.dp))

            // ====== 成绩（Phase 12 新增）======
            Text("成绩（留空 = 不计入 GPA）", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.creditText,
                    onValueChange = viewModel::updateCreditText,
                    label = { Text("学分") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = state.gradePointText,
                    onValueChange = viewModel::updateGradePointText,
                    label = { Text("绩点 0.0-${state.gpaRule.scaleMax}") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(8.dp))

            // 百分制分数 → 按学校规则自动换算绩点（Phase 30）
            OutlinedTextField(
                value = state.scoreText,
                onValueChange = viewModel::updateScoreText,
                label = { Text("百分制分数（自动换算绩点）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = state.gradePointFromScore?.let { gp ->
                    { Text("按学校规则换算：${"%.1f".format(gp)} 绩点") }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // ====== 成绩记录入口（Phase 30）======
            //
            // 放在「成绩」这一区的末尾，而不是页面底部 ——
            // 成绩记录就是「成绩」的展开，两者挨着用户才想得到。
            //
            // 只在**编辑已有课程**时出现：新建的课还没有 id，
            // 成绩记录要挂在课程上（course_records.courseId → courses.id，CASCADE），
            // 课还没保存就没有可挂的 id。
            if (state.isEdit) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onOpenRecords(state.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.course_record_entry))
                }
                Text(
                    text = stringResource(R.string.course_record_entry_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))

            state.errorMessage?.let { msg ->
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { viewModel.save() },
                enabled = state.isValid && !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.isEdit) "保存修改" else "添加课程")
            }

            // 删除放**底部** —— 顶栏那个 🗑 跟「保存」挨着，太容易误触
            if (state.isEdit) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = viewModel::delete,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(Modifier.height(24.dp))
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
    val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val dayLabel = dayLabels.getOrElse(session.dayOfWeek - 1) { "周一" }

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
private fun InlineError(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun TimeRow(label: String, minutes: Int, onMinutesChange: (Int) -> Unit) {
    var text by remember(minutes) { mutableStateOf(DateUtils.formatMinutesOfDay(minutes)) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(64.dp),
        )
        OutlinedTextField(
            value = text,
            onValueChange = { newText ->
                text = newText
                DateUtils.parseMinutesOfDay(newText)?.let(onMinutesChange)
            },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 课程名卡片（滴答清单式）
 *
 * 左边一个颜色圆点，右边是名称 —— 名字和颜色本来就是同一件事。
 * 原来分成两块（名称在最上、颜色在页面中部），改个颜色要滚半屏。
 *
 * @param accent 当前课程色（画成圆点）
 */
@Composable
private fun CourseNameCard(
    name: String,
    accent: Color,
    isError: Boolean,
    onNameChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = name,
        onValueChange = onNameChange,
        placeholder = { Text("课程名称") },
        singleLine = true,
        isError = isError,
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        },
        modifier = Modifier.fillMaxWidth(),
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
