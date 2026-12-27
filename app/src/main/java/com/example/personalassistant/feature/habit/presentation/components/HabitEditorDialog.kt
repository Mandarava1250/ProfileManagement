package com.example.personalassistant.feature.habit.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.components.AppSwitchRow
import com.example.personalassistant.core.ui.components.ClockTimePickerDialog
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.ui.theme.onColorFor
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType
import com.example.personalassistant.feature.habit.presentation.HabitEditorState
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HabitIconPalette = listOf(
    Color(0xFF7B8CC4), Color(0xFF4DA3FF), Color(0xFFF4A3B5), Color(0xFF5BC8F0),
    Color(0xFF8FD16A), Color(0xFFFFD166), Color(0xFFF78CA0), Color(0xFF4FC3F7),
    Color(0xFF7E6BF2), Color(0xFF39C5A4), Color(0xFFFFA94D), Color(0xFFF06666),
    Color(0xFF5DA9E9), Color(0xFF7AC943), Color(0xFFF2C94C), Color(0xFF56CCF2),
    Color(0xFFBB6BD9), Color(0xFFEB5757),
)

private val HabitEncouragements = listOf(
    "好好放松一下自己",
    "今天也向前一点点",
    "慢慢来，比较快",
    "坚持本身就是答案",
)

private val HabitGroups = listOf("上午", "下午", "晚上", "其他")

/** 新建 / 编辑习惯：先选名称与图标，再配置频率、目标与提醒。 */
@Composable
fun HabitEditorDialog(
    state: HabitEditorState,
    onChange: (HabitEditorState) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var step by rememberSaveable(state.id) { mutableStateOf(1) }
    var goalDialog by remember { mutableStateOf(false) }
    var startDateDialog by remember { mutableStateOf(false) }
    var durationDialog by remember { mutableStateOf(false) }
    var groupDialog by remember { mutableStateOf(false) }
    var reminderDialog by remember { mutableStateOf(false) }

    val closeOrBack = {
        if (step == 2) step = 1 else onDismiss()
    }
    BackHandler(onBack = closeOrBack)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(LocalAppSurfaces.current.paper),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = closeOrBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                    )
                }
                Text(
                    text = if (state.isEditing) "编辑习惯" else "新习惯",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }

            if (step == 1) {
                StepOne(state, onChange, Modifier.weight(1f))
            } else {
                StepTwo(
                    state = state,
                    onChange = onChange,
                    onEditGoal = { goalDialog = true },
                    onEditStartDate = { startDateDialog = true },
                    onEditDuration = { durationDialog = true },
                    onEditGroup = { groupDialog = true },
                    onAddReminder = { reminderDialog = true },
                    modifier = Modifier.weight(1f),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = {
                        if (step == 1) step = 2 else onConfirm()
                    },
                    enabled = step == 1 || state.name.isNotBlank(),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(
                        text = if (step == 1) "下一步" else "保存",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (goalDialog) {
        GoalDialog(
            initialCount = state.targetCount,
            initialUnit = state.unit,
            onConfirm = { count, unit ->
                onChange(state.copy(targetCount = count, unit = unit))
                goalDialog = false
            },
            onDismiss = { goalDialog = false },
        )
    }
    if (startDateDialog) {
        StartDateDialog(
            initial = state.startDate,
            onConfirm = { millis ->
                onChange(state.copy(startDate = millis))
                startDateDialog = false
            },
            onDismiss = { startDateDialog = false },
        )
    }
    if (durationDialog) {
        DurationDialog(
            initial = state.durationDays,
            onConfirm = { days ->
                onChange(state.copy(durationDays = days))
                durationDialog = false
            },
            onDismiss = { durationDialog = false },
        )
    }
    if (groupDialog) {
        GroupDialog(
            initial = state.groupName,
            onConfirm = { group ->
                onChange(state.copy(groupName = group))
                groupDialog = false
            },
            onDismiss = { groupDialog = false },
        )
    }
    if (reminderDialog) {
        ClockTimePickerDialog(
            title = "提醒时间",
            initial = LocalTime.of(8, 0),
            initialZone = ZoneId.systemDefault(),
            onConfirm = { time, _ ->
                val minute = time.hour * 60 + time.minute
                onChange(state.copy(reminders = (state.reminders + minute).distinct().sorted()))
                reminderDialog = false
            },
            onDismiss = { reminderDialog = false },
        )
    }
}

@Composable
private fun StepOne(
    state: HabitEditorState,
    onChange: (HabitEditorState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentEncouragement = state.encouragement
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HabitEditorCard(title = "习惯名称") {
            HabitSingleLineField(
                value = state.name,
                placeholder = "例如：冥想",
                onValueChange = { onChange(state.copy(name = it)) },
            )
        }

        HabitEditorCard(title = "图标") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HabitIcons.availableKeys.chunked(7).forEach { rowKeys ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowKeys.forEach { key ->
                            val index = HabitIcons.availableKeys.indexOf(key)
                            val color = HabitIconPalette[index % HabitIconPalette.size]
                            val selected = key == state.iconKey
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (selected) 2.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        onChange(state.copy(iconKey = key, color = color.toArgb()))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = HabitIcons.resolve(key),
                                    contentDescription = key,
                                    tint = onColorFor(color),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        repeat(7 - rowKeys.size) { Spacer(Modifier.size(40.dp)) }
                    }
                }
            }
        }

        HabitEditorCard(
            title = "鼓励语",
            trailing = {
                IconButton(
                    onClick = {
                        val next = HabitEncouragements[
                            (HabitEncouragements.indexOf(currentEncouragement) + 1)
                                .mod(HabitEncouragements.size)
                        ]
                        onChange(state.copy(encouragement = next))
                    },
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "换一句鼓励语")
                }
            },
        ) {
            HabitSingleLineField(
                value = state.encouragement,
                placeholder = "写一句鼓励自己的话",
                onValueChange = { onChange(state.copy(encouragement = it)) },
            )
        }
    }
}

@Composable
private fun StepTwo(
    state: HabitEditorState,
    onChange: (HabitEditorState) -> Unit,
    onEditGoal: () -> Unit,
    onEditStartDate: () -> Unit,
    onEditDuration: () -> Unit,
    onEditGroup: () -> Unit,
    onAddReminder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HabitEditorCard(title = "频率") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    listOf(
                        HabitTargetType.DAILY to "按天",
                        HabitTargetType.WEEKLY to "按周",
                        HabitTargetType.INTERVAL to "按时间间隔",
                    ).forEach { (type, label) ->
                        val selected = state.targetType == type
                        Column(
                            modifier = Modifier.clickable {
                                onChange(state.copy(targetType = type))
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = label,
                                fontSize = 15.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(if (type == HabitTargetType.INTERVAL) 72.dp else 28.dp)
                                    .height(2.dp)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else Color.Transparent
                                    ),
                            )
                        }
                    }
                }
                when (state.targetType) {
                    HabitTargetType.DAILY -> WeekdayPicker(state, onChange)
                    HabitTargetType.WEEKLY -> WeeklyDayCountPicker(state, onChange)
                    HabitTargetType.INTERVAL -> IntervalPicker(state, onChange)
                }
            }
        }

        HabitEditorCard(title = "目标") {
            val unit = state.unit.ifBlank { "次" }
            val per = if (state.targetType == HabitTargetType.WEEKLY) "周" else "天"
            HabitPropertyRow(
                title = "目标",
                value = "${state.targetCount}$unit/$per",
                onClick = onEditGoal,
            )
            HabitPropertyRow(
                title = "开始日期",
                value = formatMonthDay(state.startDate),
                onClick = onEditStartDate,
            )
            HabitPropertyRow(
                title = "坚持天数",
                value = state.durationDays.ifBlank { "永远" } +
                    state.durationDays.ifBlank { "" }.takeIf { it.isNotBlank() }?.let { " 天" }.orEmpty(),
                onClick = onEditDuration,
            )
        }

        HabitEditorCard(
            title = "所属分组",
            trailing = {
                IconButton(onClick = onEditGroup) {
                    Icon(Icons.Rounded.Add, contentDescription = "新建分组")
                }
            },
        ) {
            val groups = if (state.groupName.isNotBlank() && state.groupName !in HabitGroups) {
                HabitGroups + state.groupName
            } else {
                HabitGroups
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { group ->
                    val selected = if (group == "其他") state.groupName.isBlank()
                    else state.groupName == group
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .clickable {
                                onChange(state.copy(groupName = if (group == "其他") "" else group))
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = group,
                            fontSize = 14.sp,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        HabitEditorCard(title = "提醒") {
            Column {
                state.reminders.forEach { minute ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = DateUtils.formatMinutesOfDay(minute),
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            onChange(state.copy(reminders = state.reminders - minute))
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "删除提醒")
                        }
                    }
                }
                TextButton(
                    onClick = onAddReminder,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加")
                }
            }
        }

        AppSwitchRow(
            icon = Icons.Rounded.Refresh,
            title = "自动弹出打卡日志",
            checked = state.autoOpenLog,
            onCheckedChange = { onChange(state.copy(autoOpenLog = it)) },
        )
    }
}

@Composable
private fun WeekdayPicker(state: HabitEditorState, onChange: (HabitEditorState) -> Unit) {
    val mask = if (state.scheduleDays == 0) 0x7f else state.scheduleDays
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { index, label ->
            val selected = (mask and (1 shl index)) != 0
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .clickable {
                        val next = mask xor (1 shl index)
                        onChange(state.copy(scheduleDays = if (next == 0) 0 else next))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun WeeklyDayCountPicker(state: HabitEditorState, onChange: (HabitEditorState) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (1..7).forEach { count ->
            val selected = state.targetCount == count.toString()
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onChange(state.copy(targetCount = count.toString())) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = count.toString(),
                    fontSize = if (selected) 18.sp else 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Text(
        text = "每周 ${state.targetCount} 天",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun IntervalPicker(state: HabitEditorState, onChange: (HabitEditorState) -> Unit) {
    val days = state.intervalDays.toIntOrNull()?.coerceAtLeast(1) ?: 1
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = {
            onChange(state.copy(intervalDays = (days - 1).coerceAtLeast(1).toString()))
        }) { Text("−") }
        Text(
            text = "每 $days 天",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        TextButton(onClick = {
            onChange(state.copy(intervalDays = (days + 1).coerceAtMost(365).toString()))
        }) { Text("＋") }
    }
}

@Composable
private fun HabitEditorCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun HabitSingleLineField(value: String, placeholder: String, onValueChange: (String) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    innerTextField()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun HabitPropertyRow(title: String, value: String, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = title, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(text = value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(text = "  ›", fontSize = 18.sp, color = MaterialTheme.colorScheme.outline)
        }
        HorizontalDivider(color = LocalAppSurfaces.current.divider)
    }
}

@Composable
private fun GoalDialog(
    initialCount: String,
    initialUnit: String,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var count by remember { mutableStateOf(initialCount) }
    var unit by remember { mutableStateOf(initialUnit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("目标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = count,
                    onValueChange = { count = it.filter(Char::isDigit) },
                    label = { Text("次数") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = unit,
                    onValueChange = { unit = it },
                    label = { Text("单位（次 / 分钟 / 页 / 杯）") },
                    singleLine = true,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(count, unit) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun StartDateDialog(initial: Long, onConfirm: (Long) -> Unit, onDismiss: () -> Unit) {
    val formatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA) }
    var text by remember {
        mutableStateOf(
            Instant.ofEpochMilli(initial).atZone(ZoneId.systemDefault()).toLocalDate().format(formatter)
        )
    }
    val parsed = DateUtils.parseDate(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("开始日期") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("yyyy-MM-dd") },
                isError = parsed == null,
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let(onConfirm) }, enabled = parsed != null) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun DurationDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val presets = listOf(
        "" to "永远",
        "7" to "7天",
        "21" to "21天",
        "30" to "30天",
        "100" to "100天",
        "365" to "365天",
    )
    val presetValues = presets.map { it.first }.toSet()
    var selected by remember {
        mutableStateOf(if (initial in presetValues) initial else "custom")
    }
    var custom by remember {
        mutableStateOf(if (initial in presetValues) "" else initial)
    }
    val valid = selected != "custom" || (custom.toIntOrNull()?.let { it >= 1 } == true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("坚持天数") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                (presets + ("custom" to "自定义")).forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = value }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected == value,
                            onClick = { selected = value },
                        )
                        Text(text = label, fontSize = 16.sp)
                    }
                }
                if (selected == "custom") {
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it.filter(Char::isDigit) },
                        label = { Text("自定义天数") },
                        isError = !valid,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(if (selected == "custom") custom else selected)
                },
                enabled = valid,
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun GroupDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("所属分组") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("分组名称") },
                singleLine = true,
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun formatMonthDay(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA))
