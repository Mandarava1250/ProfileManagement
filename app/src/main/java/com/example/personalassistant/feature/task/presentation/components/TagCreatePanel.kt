package com.example.personalassistant.feature.task.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.onColorFor
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.presentation.util.DefaultTagPalette

/**
 * 标签创建面板：默认标签建议 + 自定义标签名称 + 颜色选择。
 *
 * 任务编辑页的标签选择弹层与详情页的新建标签弹层共用这份交互，
 * 保证「默认标签 / 自定义名称 / 选颜色」三条路径在任何入口都一致。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagCreatePanel(
    existingTags: List<Tag>,
    onCreate: (displayName: String, colorHex: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = remember { DefaultTagPalette.entries }
    var input by remember { mutableStateOf("") }
    var selectedHex by remember { mutableStateOf(DefaultTagPalette.defaultEntry.hex) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val trimmed = input.trim()
    val existing = existingTags.firstOrNull { it.displayName.equals(trimmed, ignoreCase = true) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "默认标签",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DefaultTagPalette.defaultSuggestions.forEachIndexed { index, suggestion ->
                val selected = trimmed.equals(suggestion.displayName, ignoreCase = true) &&
                    selectedHex == suggestion.colorHex
                TagChip(
                    tag = Tag(
                        id = -(index + 1L),
                        nameNormalized = Tag.normalize(suggestion.displayName),
                        displayName = suggestion.displayName,
                        colorHex = suggestion.colorHex,
                    ),
                    selected = selected,
                    onClick = {
                        input = suggestion.displayName
                        selectedHex = suggestion.colorHex
                        errorText = null
                    },
                )
            }
        }

        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                errorText = null
            },
            placeholder = { Text("自定义标签名称") },
            singleLine = true,
            isError = errorText != null,
            supportingText = when {
                errorText != null -> {
                    { Text(errorText.orEmpty()) }
                }
                existing != null -> {
                    { Text("已有同名标签，添加后会直接选中") }
                }
                else -> null
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = "选择颜色",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            palette.forEach { entry ->
                val color = Color(entry.hex)
                val selected = entry.hex == selectedHex
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(color)
                        .clickable {
                            selectedHex = entry.hex
                            errorText = null
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "已选颜色 ${entry.displayName}",
                            tint = onColorFor(color),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Button(
                onClick = {
                    when {
                        trimmed.isEmpty() -> errorText = "标签名不能为空"
                        else -> {
                            onCreate(trimmed, selectedHex)
                            input = ""
                            errorText = null
                        }
                    }
                },
                enabled = trimmed.isNotEmpty(),
            ) {
                Text(if (existing != null) "使用标签" else "添加标签")
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
