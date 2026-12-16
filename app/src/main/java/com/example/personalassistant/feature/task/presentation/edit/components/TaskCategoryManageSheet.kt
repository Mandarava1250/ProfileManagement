package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.personalassistant.core.category.CategoryNaming
import com.example.personalassistant.core.category.CategoryPalette
import com.example.personalassistant.core.ui.components.ColorPickerRow
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.feature.task.domain.model.TaskCategory

/**
 * Phase 34: task category management (create / rename / delete / recolor)
 *
 * Built-in categories cannot be deleted, same rule as finance and calendar side.
 * Name validation reuses [CategoryNaming.validateName], so wording matches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskCategoryManageSheet(
    categories: List<TaskCategory>,
    onCreate: (String, Long) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onColorChange: (Long, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showCreate by remember { mutableStateOf(false) }
    var renamingId by remember { mutableStateOf<Long?>(null) }
    var coloringId by remember { mutableStateOf<Long?>(null) }

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
        ) {
            Text(
                text = "管理分类",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(AppSpacing.md))

            Button(
                onClick = { showCreate = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(AppSpacing.xs))
                Text("新建分类")
            }
            Spacer(Modifier.height(AppSpacing.md))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs),
            ) {
                items(categories, key = { it.id }) { category ->
                    CategoryManageRow(
                        category = category,
                        onRename = { renamingId = category.id },
                        onColor = { coloringId = category.id },
                        onDelete = { onDelete(category.id) },
                    )
                }
            }
            Spacer(Modifier.height(AppSpacing.lg))
        }
    }

    if (showCreate) {
        CategoryEditDialog(
            title = "新建分类",
            initialName = "",
            initialColor = TaskCategory.CUSTOM_COLOR_HEX,
            existingNames = categories.map { it.name }.toSet(),
            onConfirm = { name, color ->
                onCreate(name, color)
                showCreate = false
            },
            onDismiss = { showCreate = false },
        )
    }

    renamingId?.let { id ->
        val target = categories.firstOrNull { it.id == id }
        if (target != null) {
            CategoryEditDialog(
                title = "重命名分类",
                initialName = target.name,
                initialColor = target.colorHex,
                existingNames = categories.map { it.name }.toSet(),
                selfName = target.name,
                onConfirm = { name, _ ->
                    onRename(id, name)
                    renamingId = null
                },
                onDismiss = { renamingId = null },
            )
        }
    }

    coloringId?.let { id ->
        val target = categories.firstOrNull { it.id == id }
        if (target != null) {
            ColorPickDialog(
                title = "分类颜色",
                initialColor = target.colorHex,
                onConfirm = { color ->
                    onColorChange(id, color)
                    coloringId = null
                },
                onDismiss = { coloringId = null },
            )
        }
    }
}

/** One row in the management list: color dot, name, rename / recolor / delete. */
@Composable
private fun CategoryManageRow(
    category: TaskCategory,
    onRename: () -> Unit,
    onColor: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .padding(vertical = AppSpacing.xs),
    ) {
        // color dot: tap it to recolor
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(Color(category.colorHex))
                .clickable(onClick = onColor),
        )
        Spacer(Modifier.width(AppSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.name,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (category.isDefault) {
                Text(
                    text = "内置分类",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onRename) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "重命名",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete, enabled = !category.isDefault) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = "删除",
                tint = if (category.isDefault) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

/**
 * Create / rename dialog (name + color).
 *
 * Name validation goes through [CategoryNaming.validateName] so the wording
 * matches the finance and calendar side exactly.
 */
@Composable
private fun CategoryEditDialog(
    title: String,
    initialName: String,
    initialColor: Long,
    existingNames: Set<String>,
    selfName: String? = null,
    onConfirm: (String, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor) }
    val nameError = CategoryNaming.validateName(name, existingNames, selfName)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { msg -> { Text(msg) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(AppSpacing.sm))
                Text(
                    text = "颜色",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(AppSpacing.xs))
                ColorPickerRow(
                    colors = CategoryPalette.EVENT_PRESET,
                    selectedColor = color.toInt(),
                    onSelect = { picked -> color = picked.toLong() and 0xFFFFFFFFL },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), color) },
                enabled = nameError == null && name.isNotBlank(),
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

/** Recolor dialog (pick a color only). */
@Composable
private fun ColorPickDialog(
    title: String,
    initialColor: Long,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var color by remember { mutableStateOf(initialColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            ColorPickerRow(
                colors = CategoryPalette.EVENT_PRESET,
                selectedColor = color.toInt(),
                onSelect = { picked -> color = picked.toLong() and 0xFFFFFFFFL },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(color) }) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
