package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.task.presentation.TaskContentSettingsViewModel
import com.example.personalassistant.feature.task.presentation.components.TagManageSheet
import com.example.personalassistant.feature.task.presentation.components.TaskListManageSheet
import com.example.personalassistant.feature.task.presentation.edit.components.TaskCategoryManageSheet
import kotlinx.coroutines.launch

/** 任务/清单模块的自定义内容管理入口：分类、标签、清单。 */
@Composable
fun TaskContentSection(
    snackbarHostState: SnackbarHostState? = null,
    viewModel: TaskContentSettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showCategories by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var showLists by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        if (snackbarHostState != null) {
            scope.launch { snackbarHostState.showSnackbar(text) }
        }
        viewModel.clearMessage()
    }

    Column(modifier = modifier.fillMaxWidth()) {
        ModuleHeader(icon = Icons.Rounded.Category, title = "自定义内容")
        GroupEntryRow(
            title = "任务分类",
            value = "${categories.size} 个 · 名称与颜色",
            valueMuted = true,
            icon = { RowIcon(Icons.Rounded.Category) },
            onClick = { showCategories = true },
        )
        GroupEntryRow(
            title = "标签管理",
            value = "${tags.size} 个 · 默认标签与自定义标签",
            valueMuted = true,
            icon = { RowIcon(Icons.Rounded.Label) },
            onClick = { showTags = true },
        )
        GroupEntryRow(
            title = "清单管理",
            value = "${lists.count { !it.list.isArchived }} 个 · 新建、重命名与删除",
            valueMuted = true,
            icon = { RowIcon(Icons.Rounded.FolderOpen) },
            onClick = { showLists = true },
        )
    }

    if (showCategories) {
        TaskCategoryManageSheet(
            categories = categories,
            onCreate = viewModel::createCategory,
            onRename = viewModel::renameCategory,
            onDelete = viewModel::deleteCategory,
            onColorChange = viewModel::changeCategoryColor,
            onDismiss = { showCategories = false },
        )
    }
    if (showTags) {
        TagManageSheet(
            tags = tags,
            onCreate = viewModel::createTag,
            onDelete = viewModel::deleteTag,
            onDismiss = { showTags = false },
        )
    }
    if (showLists) {
        TaskListManageSheet(
            lists = lists,
            onCreate = viewModel::createList,
            onRename = viewModel::renameList,
            onDelete = viewModel::deleteList,
            onDismiss = { showLists = false },
        )
    }
}

@Composable
private fun RowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(20.dp),
    )
}
