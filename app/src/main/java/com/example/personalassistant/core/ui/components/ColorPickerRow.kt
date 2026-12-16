package com.example.personalassistant.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing

/**
 * Phase 34：**通用**色板选择行（挑 N 个颜色里的一个）。
 *
 * ## 为什么新写一个
 *
 * 项目里此前有**三套**「挑 N 个颜色」的实现，没有共用组件：
 * - 记账的 `ColorPickerSheet` —— public，但色板**写死**在文件里
 * - 日历的 `ColorPickerRow` —— private，不可用
 * - 任务的 `ColorSwatch` —— private，且与「新建标签」表单耦合
 *
 * 任务分类要挑色（Phase 34），日历 / 记账的分类也要挑色 ——
 * 放在 `core/ui/components/` 是所有 feature 都能依赖的层（与
 * `core/category/IconRegistry` 同一套理由）。
 *
 * @param colors 可选颜色（ARGB Int）
 * @param selectedColor 当前选中的颜色（ARGB Int）；null = 没选
 * @param onSelect 选中回调（ARGB Int）
 * @param swatchSize 色块直径
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerRow(
    colors: List<Int>,
    selectedColor: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    swatchSize: Int = 44,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        colors.forEach { color ->
            val selected = color == selectedColor
            val containerColor = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
            Surface(
                modifier = Modifier.size(swatchSize.dp),
                shape = CircleShape,
                color = containerColor,
                onClick = { onSelect(color) },
            ) {
                Box(
                    modifier = Modifier.size((swatchSize - 16).dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.size((swatchSize - 16).dp),
                        shape = CircleShape,
                        color = Color(color),
                        content = {},
                    )
                }
            }
        }
    }
}
