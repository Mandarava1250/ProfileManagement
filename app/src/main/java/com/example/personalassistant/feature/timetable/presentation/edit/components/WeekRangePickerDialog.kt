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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    val total = maxWeek.coerceIn(1, 30)

    var selected by rememberSaveable {
        mutableStateOf(initialWeeks.filter { it in 1..total }.toSet())
    }
    /** 快捷档：null = 没有快捷生效（用户手动改过） */
    var quickMode by rememberSaveable { mutableStateOf<String?>(null) }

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择上课周数") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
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

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..total).chunked(4).forEach { rowItems ->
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
                            // 补齐最后一行，让格子宽度一致
                            repeat(4 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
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
