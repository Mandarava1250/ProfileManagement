package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

internal fun clockTimeToLocalTime(hour12: Int, minute: Int, isPm: Boolean): LocalTime {
    val hour = when {
        isPm && hour12 == 12 -> 12
        isPm -> hour12 + 12
        hour12 == 12 -> 0
        else -> hour12
    }
    return LocalTime.of(hour, minute)
}

internal fun localTimeToClockHour(time: LocalTime): Int = ((time.hour + 11) % 12) + 1

internal fun clockZoneLabel(zone: ZoneId): String {
    val city = zone.id.substringAfterLast('/').replace('_', ' ')
    val localizedCity = zoneChineseName(zone)
    val suffix = if (zone == ZoneId.systemDefault()) " · 本地" else ""
    val offset = Instant.now().atZone(zone).offset.id.replace("Z", "UTC+0")
    return localizedCity + " (" + offset + ")" + suffix
}

/** 常见时区的稳定中文名；未知时区优先取系统中文名，再退回 IANA 名称。 */
private val zoneChineseName: (ZoneId) -> String = { zone ->
    val fallbackCity = zone.id.substringAfterLast('/').replace('_', ' ')
    when {
        zone.id == "GMT" || zone.id == "Etc/GMT" || zone.id == "Etc/GMT+0" || zone.id == "Etc/GMT-0" -> "格林尼治标准时间"
        zone.id.startsWith("Etc/GMT+") || zone.id.startsWith("Etc/GMT-") -> {
            // IANA 的 Etc/GMT±N 符号与常见时区偏移相反：Etc/GMT+8 = UTC-08:00。
            val ianaSign = zone.id.removePrefix("Etc/GMT").take(1)
            val sign = if (ianaSign == "+") "-" else "+"
            val hours = zone.id.removePrefix("Etc/GMT").drop(1)
            "UTC" + sign + hours + " 时区"
        }
        zone.id.startsWith("Asia/Shanghai") || zone.id == "Asia/Chongqing" || zone.id == "Asia/Harbin" || zone.id == "Asia/Urumqi" -> "中国标准时间"
        zone.id == "Asia/Hong_Kong" -> "香港时间"
        zone.id == "Asia/Macau" -> "澳门时间"
        zone.id == "Asia/Taipei" -> "台北时间"
        zone.id == "Asia/Tokyo" -> "日本时间"
        zone.id == "Asia/Seoul" -> "韩国时间"
        zone.id == "Asia/Singapore" -> "新加坡时间"
        zone.id == "Asia/Bangkok" -> "曼谷时间"
        zone.id == "Asia/Kolkata" || zone.id == "Asia/Calcutta" -> "印度时间"
        zone.id == "Asia/Dubai" -> "迪拜时间"
        zone.id == "Europe/London" -> "英国时间"
        zone.id == "Europe/Paris" -> "中欧时间"
        zone.id == "Europe/Berlin" -> "中欧时间"
        zone.id == "Europe/Moscow" -> "莫斯科时间"
        zone.id == "America/New_York" -> "美国东部时间"
        zone.id == "America/Chicago" -> "美国中部时间"
        zone.id == "America/Denver" -> "美国山地时间"
        zone.id == "America/Los_Angeles" -> "美国太平洋时间"
        zone.id == "America/Sao_Paulo" -> "巴西时间"
        zone.id == "Australia/Sydney" -> "悉尼时间"
        zone.id == "Australia/Perth" -> "珀斯时间"
        zone.id == "Pacific/Auckland" -> "新西兰时间"
        zone.id == "Africa/Cairo" -> "开罗时间"
        zone.id == "Africa/Johannesburg" -> "南非时间"
        zone.id == "Africa/Windhoek" -> "中非时间"
        zone.id == "America/Punta_Arenas" -> "蓬塔阿雷纳斯时间"
        zone.id == "Antarctica/Troll" -> "特罗尔研究站时间"
        zone.id == "Asia/Barnaul" -> "巴尔瑙尔时间"
        zone.id == "Asia/Famagusta" -> "东欧时间"
        zone.id == "Asia/Qostanay" -> "库斯塔奈时间"
        zone.id == "Asia/Srednekolymsk" -> "中科雷姆斯克时间"
        zone.id == "Asia/Tomsk" -> "托木斯克时间"
        zone.id == "Europe/Astrakhan" -> "阿斯特拉罕时间"
        zone.id == "Europe/Kirov" -> "莫斯科时间"
        zone.id == "Europe/Saratov" -> "萨拉托夫时间"
        zone.id == "Europe/Ulyanovsk" -> "乌里扬诺夫斯克时间"
        zone.id == "MET" -> "中欧时间"
        zone.id == "Pacific/Bougainville" -> "布干维尔时间"
        zone.id == "UTC" || zone.id == "Etc/UTC" -> "协调世界时"
        else -> zone.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.CHINA)
            .takeIf { it != zone.id && it != fallbackCity && it.isNotBlank() && it.any(::isCjk) }
            ?: regionDisplayName(zone.id)
    }
}

private fun isCjk(char: Char): Boolean = char in '\u4e00'..'\u9fff'

/** Android 个别时区没有中文译名时，用中文区域名兜底，避免回退成全英文。 */
private fun regionDisplayName(zoneId: String): String = when (zoneId.substringBefore('/')) {
    "Africa" -> "非洲时间"
    "America" -> "美洲时间"
    "Antarctica" -> "南极洲时间"
    "Asia" -> "亚洲时间"
    "Atlantic" -> "大西洋时间"
    "Australia" -> "澳大利亚时间"
    "Europe" -> "欧洲时间"
    "Indian" -> "印度洋时间"
    "Pacific" -> "太平洋时间"
    else -> "地区时间"
}

@Composable
internal fun ClockTimePickerDialog(
    title: String,
    initial: LocalTime,
    initialZone: ZoneId,
    onConfirm: (LocalTime, ZoneId) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingMidnight by remember { mutableStateOf(false) }
    var zone by remember { mutableStateOf(initialZone) }
    var showZonePicker by remember { mutableStateOf(false) }
    var hour12 by remember { mutableIntStateOf(localTimeToClockHour(initial)) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var isPm by remember { mutableStateOf(initial.hour >= 12) }
    var selectingMinute by remember { mutableStateOf(false) }

    if (pendingMidnight) {
        AlertDialog(
            onDismissRequest = { pendingMidnight = false },
            title = { Text("确认时间") },
            text = { Text("12小时制的‘上午12: 00’实际上是 24 小时制的‘00: 00'，确定要设置成这个时间吗？") },
            confirmButton = {
                TextButton(onClick = {
                    pendingMidnight = false
                    onConfirm(LocalTime.MIDNIGHT, zone)
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { pendingMidnight = false }) { Text("取消") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            ClockPickerContent(
                hour12 = hour12,
                minute = minute,
                isPm = isPm,
                selectingMinute = selectingMinute,
                onHour = { hour12 = it; selectingMinute = false },
                onMinute = { minute = it; selectingMinute = true },
                onPeriod = { isPm = it },
                zoneLabel = clockZoneLabel(zone),
                onZoneClick = { showZonePicker = true },
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val selected = clockTimeToLocalTime(hour12, minute, isPm)
                if (selected == LocalTime.MIDNIGHT) pendingMidnight = true else onConfirm(selected, zone)
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )

    if (showZonePicker) {
        ClockTimeZonePickerDialog(
            current = zone,
            onSelect = { zone = it; showZonePicker = false },
            onDismiss = { showZonePicker = false },
        )
    }
}

@Composable
private fun ClockPickerContent(
    hour12: Int,
    minute: Int,
    isPm: Boolean,
    selectingMinute: Boolean,
    onHour: (Int) -> Unit,
    onMinute: (Int) -> Unit,
    onPeriod: (Boolean) -> Unit,
    zoneLabel: String,
    onZoneClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            TextButton(onClick = { onHour(hour12) }) {
                Text(
                    hour12.toString().padStart(2, '0'),
                    color = if (!selectingMinute) primary else primary.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Light,
                )
            }
            Text(":", style = MaterialTheme.typography.headlineLarge, color = primary)
            TextButton(onClick = { onMinute(minute) }) {
                Text(
                    minute.toString().padStart(2, '0'),
                    color = if (selectingMinute) primary else primary.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Light,
                )
            }
            Column(Modifier.padding(start = AppSpacing.xs), horizontalAlignment = Alignment.CenterHorizontally) {
                PeriodText("上午", selected = !isPm, primary = primary) { onPeriod(false) }
                PeriodText("下午", selected = isPm, primary = primary) { onPeriod(true) }
            }
        }
        val values = if (selectingMinute) (0..55 step 5).toList() else listOf(12, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)
        ClockDial(
            values = values,
            selectedValue = if (selectingMinute) minute else hour12,
            onSelect = { if (selectingMinute) onMinute(it) else onHour(it) },
            primary = primary,
            emptyColor = muted,
        )
        Spacer(Modifier.height(AppSpacing.xs))
        TextButton(onClick = onZoneClick) { Text(zoneLabel) }
    }
}

@Composable
private fun PeriodText(text: String, selected: Boolean, primary: Color, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (selected) primary else primary.copy(alpha = 0.45f),
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xxs),
    )
}

@Composable
private fun ClockDial(
    values: List<Int>,
    selectedValue: Int,
    onSelect: (Int) -> Unit,
    primary: Color,
    emptyColor: Color,
) {
    Box(
        modifier = Modifier.padding(top = AppSpacing.md).size(280.dp)
            .pointerInput(values, selectedValue) {
                detectTapGestures { offset ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val angle = Math.toDegrees(kotlin.math.atan2((offset.x - center.x).toDouble(), (center.y - offset.y).toDouble()))
                    val normalized = ((angle + 360) % 360) / 360f
                    onSelect(values[((normalized * values.size).roundToInt()) % values.size])
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val radius = size.minDimension / 2
            drawCircle(emptyColor.copy(alpha = 0.22f), radius, center)
            val selectedIndex = values.indexOf(selectedValue).takeIf { it >= 0 } ?: 0
            val angle = Math.toRadians(-90.0 + selectedIndex * 360.0 / values.size)
            val pointer = Offset(
                center.x + (radius * 0.72f * kotlin.math.cos(angle)).toFloat(),
                center.y + (radius * 0.72f * kotlin.math.sin(angle)).toFloat(),
            )
            drawLine(primary, center, pointer, strokeWidth = 2.dp.toPx())
            drawCircle(primary, 5.dp.toPx(), center)
            drawCircle(primary, 22.dp.toPx(), pointer)
            drawCircle(primary.copy(alpha = 0.35f), radius, center, style = Stroke(1.dp.toPx()))
        }
        values.forEachIndexed { index, value ->
            val angle = Math.toRadians(-90.0 + index * 360.0 / values.size)
            Box(
                Modifier.offset(
                    x = (98f * kotlin.math.cos(angle)).dp,
                    y = (98f * kotlin.math.sin(angle)).dp,
                ).clickable { onSelect(value) },
            ) {
                Text(
                    value.toString().padStart(2, '0'),
                    color = if (value == selectedValue) Color.White else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun ClockTimeZonePickerDialog(current: ZoneId, onSelect: (ZoneId) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val allZones = remember { ZoneId.getAvailableZoneIds().map { ZoneId.of(it) }.sortedBy { it.id } }
    val filtered = allZones.filter {
        query.isBlank() || it.id.contains(query, ignoreCase = true) ||
            clockZoneLabel(it).contains(query, ignoreCase = true) ||
            it.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH).contains(query, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择时区") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索时区或城市") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.xs))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.id }) { zone ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelect(zone) }.padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(clockZoneLabel(zone), style = MaterialTheme.typography.bodyLarge)
                            if (zone == current) Text("✓", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
