package com.example.personalassistant.feature.task.presentation.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.navigation.LocalSnackbarMessenger
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.feature.task.presentation.detail.sections.BasicInfoSection
import com.example.personalassistant.feature.task.presentation.detail.sections.SubTaskSection
import com.example.personalassistant.feature.task.presentation.detail.sections.TagSection
import com.example.personalassistant.feature.task.presentation.edit.components.TaskAttachmentSection
import com.example.personalassistant.feature.task.presentation.util.TagPaletteSource
import dagger.hilt.android.EntryPointAccessors
import androidx.compose.ui.platform.LocalContext

/**
 * Phase 6b→6c：任务详情页
 *
 * - 顶部 AppBar：返回 + 「任务详情」 + 编辑按钮 -> 跳 [Screen.EditTask]
 * - 主体：verticalScroll Column，按 sections 顺序展示
 *   1) [BasicInfoSection] - 任务基本信息（只读）
 *   2) [SubTaskSection] - 子清单（可增删改）
 *   3) [TagSection] - 标签（Phase 6c 新增，可打 / 卸 / 新建）
 *   4) [TaskAttachmentSection] - 已保存的附件（可打开查看）
 * - task 被删除（task == null）时自动 popBackStack
 * - errorMessage 通过 SnackbarHost 一次性提示
 *
 * Sections 模式（plan v3.1 扩展点）：所有 section 独立 Composable，独立文件
 * （见 [BasicInfoSection] / [SubTaskSection] / [TagSection]）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    taskId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    viewModel: TaskDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // ===== TagPaletteSource 通过 Hilt EntryPoint 取（Composable 不好直接 @Inject） =====
    val context = LocalContext.current
    val paletteSource = remember(context) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            TagPaletteEntryPoint::class.java
        )
        entryPoint.tagPaletteSource()
    }

    // ===== task 被删除 / 深链指向的内容不存在 =====
    //
    // 提示走**跨屏通道**（NavHost 那层的 Snackbar），本屏退了它也还在 ——
    // 用户点的是一条通知，看到「闪一下详情页又弹回」会不知道到底发生了什么。
    val messenger = LocalSnackbarMessenger.current
    LaunchedEffect(state.task) {
        if (!state.isLoading && state.task == null) {
            // ⚠️ 不能静默返回：什么都不说的话，用户只会觉得「这 App 卡了」。
            messenger.show("这条内容已不存在，可能已被删除")
            onBack()
        }
    }

    // ===== errorMessage 一次性 snackbar =====
    LaunchedEffect(state.errorMessage) {
        val msg = state.errorMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissError()
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text(stringResource(R.string.task_detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onEdit(taskId) },
                        enabled = state.task != null,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "编辑",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val task = state.task
        if (task != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
            ) {
                // ===== Section 1: BasicInfo =====
                BasicInfoSection(
                    task = task,
                    onToggleComplete = viewModel::toggleComplete,
                )

                // ===== Section 2: Task =====
                SubTaskSection(
                    subTasks = state.subTasks,
                    completedCount = state.completedSubTaskCount,
                    input = state.newSubTaskInput,
                    onInputChange = viewModel::onNewSubTaskInputChange,
                    onAdd = viewModel::addSubTask,
                    onToggle = viewModel::toggleSubTaskComplete,
                    onDelete = viewModel::deleteSubTask,
                )

                // ===== Section 3: Tag（Phase 6c）=====
                TagSection(
                    tags = state.tags,
                    paletteSource = paletteSource,
                    onRemoveTag = viewModel::removeTag,
                    onAddTag = viewModel::addTag,
                )

                // ===== Section 4: Attachments =====
                TaskAttachmentSection(
                    attachments = task.attachments,
                    onPicked = {},
                    onRemove = {},
                    allowEditing = false,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * Phase 6c：用 Hilt EntryPoint 模式从 Composable 里拿 [TagPaletteSource]。
 *
 * - Composable 不能用 @Inject；Hilt 官方推荐用 EntryPointAccessors.fromApplication(...)
 * - 避免改 TaskDetailScreen 为 ViewModel 多接一个 use case（保持 VM 接口干净）
 */
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface TagPaletteEntryPoint {
    fun tagPaletteSource(): TagPaletteSource
}
