package com.example.personalassistant.feature.timetable.presentation.edit.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule

/**
 * 「上课周数」选择器 —— 对标滴答清单的「选择上课周数」弹窗
 *
 * ## 它解决什么
 *
 * 现在编辑页的「周次」是一个手打文本框（`周次（如 1-16，留空=全学期）`）。
 * 打错一个字符，这门课就一整学期都不显示，而且没有任何提示。
 *
 * 滴答清单的做法：弹窗里选数字，还能一键「全选 / 单周 / 双周」。
 *
 * ## 三个快捷档（跟滴答清单一致）
 *
 * | 快捷 | 含义 | 选中的周次 |
 * |---|---|---|
 * | 全选 | 整个学期每周都上 | 1..maxWeek |
 * | 单周 | 隔周上课（单周上） | 1,3,5,… |
 * | 双周 | 隔周上课（双周上） | 2,4,6,… |
 *
 * 三个快捷是**互斥的**：点其中一个会**覆盖**当前选择并高亮；
 * 之后手动点数字格子微调时，快捷高亮会取消（「全选」在集合恰好覆盖 1..maxWeek 时仍会亮）。
 *
 * ## 输出
 *
 * 回传**周次集合**（`Set<Int>`），由调用方用
 * [WeeksRule.encode] 转成 `Course.weeks` 规则串。
 *
 * @param maxWeek 学期总周数（决定网格到几周）
 * @param initialWeeks 初始选中的周次
 * @param onDismiss 取消
 * @param onConfirm 确定：回传选中的周次集合
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekRangePickerDialog(
    maxWeek: Int = 20,
    initialWeeks: Set<Int> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (Set<Int>) -> Unit,
) {
    val total = maxWeek.coerceAtLeast(1)

    val normalizedInitial = initialWeeks.filter { it in 1..total }.toSet()
    var selected by rememberSaveable { mutableStateOf(normalizedInitial) }
    /** 快捷档：null = 没有快捷生效（用户手动改过） */
    var quickMode by rememberSaveable {
        mutableStateOf(
            when {
                normalizedInitial.isEmpty() -> null
                WeeksRule.coversAll(normalizedInitial, total) -> QUICK_ALL
                normalizedInitial == WeeksRule.odd(total) -> QUICK_ODD
                normalizedInitial == WeeksRule.even(total) -> QUICK_EVEN
                else -> null
            },
        )
    }

    fun applyQuick(mode: String) {
        quickMode = mode
        selected = when (mode) {
            QUICK_ALL -> WeeksRule.all(total)
            QUICK_ODD -> WeeksRule.odd(total)
            QUICK_EVEN -> WeeksRule.even(total)
            else -> selected
        }
    }

    fun toggleWeek(week: Int) {
        selected = if (selected.contains(week)) selected - week else selected + week
        // 手动改过之后，快捷档不再「声称」当前选择
        quickMode = when {
            selected.isEmpty() -> null
            WeeksRule.coversAll(selected, total) -> QUICK_ALL
            selected == WeeksRule.odd(total) -> QUICK_ODD
            selected == WeeksRule.even(total) -> QUICK_EVEN
            else -> null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "选择上课周数",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickChip(
                    label = "全选",
                    selected = quickMode == QUICK_ALL,
                    onClick = { applyQuick(QUICK_ALL) },
                )
                QuickChip(
                    label = "单周",
                    selected = quickMode == QUICK_ODD,
                    onClick = { applyQuick(QUICK_ODD) },
                )
                QuickChip(
                    label = "双周",
                    selected = quickMode == QUICK_EVEN,
                    onClick = { applyQuick(QUICK_EVEN) },
                )
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (1..total).chunked(5).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { week ->
                            WeekCell(
                                week = week,
                                selected = selected.contains(week),
                                onClick = { toggleWeek(week) },
                            )
                        }
                        repeat(5 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            if (selected.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "至少选择 1 周",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onConfirm(selected) },
                    enabled = selected.isNotEmpty(),
                ) {
                    Text("确定")
                }
            }
        }
    }
}

/** 快捷档（全选 / 单周 / 双周） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
    )
}

/**
 * 数字格子
 *
 * ⚠️ 必须在 [RowScope] 里 —— 它用了 `weight(1f)` 才能跟同行的其他格子平分宽度。
 */
@Composable
private fun RowScope.WeekCell(
    week: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = week.toString(),
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/** 快捷档标识 */
private const val QUICK_ALL = "all"
private const val QUICK_ODD = "odd"
private const val QUICK_EVEN = "even"
