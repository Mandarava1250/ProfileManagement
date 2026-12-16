package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.personalassistant.feature.task.domain.model.TaskCategory

/**
 * 分类选择 BottomSheet
 *
 * - 传入当前选中的 category 名（可能为 null = 未分类）
 * - 传入可选分类列表（默认用 [TaskCategory.PRESETS]）
 * - onSelect(categoryName?) 回调，null 表示清除
 * - onCreate(name) 回调：用户在输入框里新起的分类名（null = 不支持新建）
 * - onManage 回调：点「管理分类…」时触发（null = 不显示那一行）
 *
 * UI 形态：顶部一个「新建分类」输入框 + 下面一列「圆点色块 + 名字 + 选中勾」
 *
 * ## Phase 34：分类有了颜色与「管理」入口
 *
 * 之前分类是 4 个写死预设 + 自由文本自建（自建的**没有颜色**，也**不能改名/删除**）。
 * 现在分类落在 `task_categories` 表里：每个分类有名字 + 颜色，可增删改。
 * 所以这个 sheet 的列表改成读传入的 [categories]（含自定义分类），
 * 并多一行「管理分类…」通往分类管理页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    currentCategoryName: String?,
    categories: List<TaskCategory> = TaskCategory.PRESETS,
    onSelect: (String?) -> Unit,
    onCreate: ((String) -> Unit)? = null,
    onManage: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by remember { mutableStateOf("") }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Text(
                text = "选择分类",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(16.dp))

            // ===== 新建分类（Phase 33）=====
            if (onCreate != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("新建分类") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val trimmed = newName.trim()
                            if (trimmed.isNotEmpty()) {
                                onCreate(trimmed)
                                newName = ""
                            }
                        },
                        enabled = newName.isNotBlank(),
                    ) {
                        Text("添加")
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // 「无分类」入口
            CategoryRow(
                // Phase 34：colorHex 是 ARGB Long —— 中性灰（与原 "#E0E0E0" 等价）
                colorHex = 0xFFE0E0E0,
                name = "无分类",
                selected = currentCategoryName == null,
                onClick = { onSelect(null) },
            )
            Spacer(Modifier.height(8.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(categories, key = { it.name }) { category ->
                    CategoryRow(
                        colorHex = category.colorHex,
                        name = category.name,
                        selected = currentCategoryName == category.name,
                        onClick = { onSelect(category.name) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            // ===== Phase 34：分类管理入口 =====
            if (onManage != null) {
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(onClick = onManage)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = "管理分类…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun CategoryRow(
    colorHex: Long,
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(Color(colorHex)),
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
