package com.example.personalassistant.feature.finance.presentation.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.personalassistant.core.category.CategoryNaming
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.AppTopBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.presentation.components.ColorPickerSheet
import com.example.personalassistant.feature.finance.presentation.components.IconPickerSheet
import kotlinx.coroutines.launch

/**
 * C 重构阶段 8：分类管理页
 *
 * - 列出全部分类
 * - FAB 添加（弹 [AddCategoryDialog]，让用户选图标）
 * - 每行右侧删除（仅非默认分类）
 * - 每行文本可点 → [RenameCategoryDialog]
 * - 每行色块可点 → [ColorPickerSheet]
 * - 每行 Edit 按钮 → [IconPickerSheet]（沿用旧能力）
 * - 每行「合并」按钮 → [MergeCategoryDialog]（Phase 30 记账改造）
 * - 每行左侧手柄长按拖动 → **组内**排序（Phase 30 记账改造）
 *
 * Snackbar 反馈：根据 [Feedback] 三档选用合适的提示（当前统一 Success/Warning/Error 提示文案）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryManagementScreen(
    onBack: () -> Unit,
    viewModel: CategoryManagementViewModel = hiltViewModel(),
) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<FinanceCategory?>(null) }
    var iconEditingFor by remember { mutableStateOf<FinanceCategory?>(null) }
    var renameTarget by remember { mutableStateOf<FinanceCategory?>(null) }
    var colorEditingFor by remember { mutableStateOf<FinanceCategory?>(null) }
    // Phase 30 记账改造：合并的源分类
    var mergeSourceFor by remember { mutableStateOf<FinanceCategory?>(null) }

    LaunchedEffect(feedback) {
        feedback?.let { fb ->
            scope.launch {
                snackbarHostState.showSnackbar(message = fb.message)
                viewModel.clearFeedback()
            }
        }
    }

    // ================================================================
    // Phase 30 记账改造：拖拽排序
    // ================================================================

    val listState = rememberLazyListState()
    val density = LocalDensity.current
    // 正在被拖的那一行 + 它跟手的视觉偏移
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    // 本次拖拽期间的**本地顺序**（扁平 id 列表）
    var localOrder by remember { mutableStateOf<List<Long>>(emptyList()) }

    val byId = remember(categories) { categories.associateBy { it.id } }
    // 拖拽中按本地顺序显示（其它行因此「让位」）
    //
    // ⚠️ 拖拽**结束后**也继续用 localOrder，直到数据库把新顺序送回来。
    // 否则松手那一瞬间画面会「闪回」旧顺序（数据库写入是异步的）——
    // 清单侧的任务列表用 VM 持有 localOrder 解决同一个问题，这里同理。
    val visibleCategories: List<FinanceCategory> = if (localOrder.isEmpty()) {
        categories
    } else {
        localOrder.mapNotNull { byId[it] }
    }

    // 数据库里的顺序变了（拖拽落库后 / 合并删了分类后）→ 同步本地顺序
    LaunchedEffect(categories) {
        if (draggingId == null) {
            localOrder = categories.map { it.id }
        }
    }

    // 某一行在列表里的高度（像素）—— 用来判断「拖过半行就换位」
    val itemHeight: (Long) -> Int = { id ->
        listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.size ?: 0
    }

    val onRowDragStart: (FinanceCategory) -> Unit = { cat ->
        draggingId = cat.id
        dragOffsetY = 0f
        localOrder = categories.map { it.id }
    }

    val onRowDrag: (Float) -> Unit = { delta ->
        dragOffsetY += delta
        val dragged = draggingId
        // ⚠️ 不能用 `return@onRowDrag`：赋值给变量的 lambda 不是 inline lambda，
        // 带标签的 return 在那里是非法语法。改成嵌套 if。
        val draggedType = if (dragged != null) byId[dragged]?.type else null
        if (dragged != null && draggedType != null) {
            // 一次拖拽可能连着越过好几行 —— 用循环把能换的都换了
            var guard = 0
            while (guard++ < 32) {
                val order = localOrder
                // **只在同一类型分组内**换位（支出组内排、收入组内排）
                val group = order.filter { byId[it]?.type == draggedType }
                val index = group.indexOf(dragged)
                if (index < 0) break
                // 向下
                val nextId = group.getOrNull(index + 1)
                val nextHeight = nextId?.let { itemHeight(it) } ?: 0
                if (nextId != null && dragOffsetY > 0f &&
                    CategoryReorder.shouldSwap(dragOffsetY, nextHeight)
                ) {
                    localOrder = order.swapPositions(dragged, nextId)
                    // 布局跟着上移了一行 —— 补偿掉视觉偏移，被拖的行才不会跳一下
                    dragOffsetY -= nextHeight
                    continue
                }
                // 向上
                val prevId = group.getOrNull(index - 1)
                val prevHeight = prevId?.let { itemHeight(it) } ?: 0
                if (prevId != null && dragOffsetY < 0f &&
                    CategoryReorder.shouldSwap(dragOffsetY, prevHeight)
                ) {
                    localOrder = order.swapPositions(dragged, prevId)
                    dragOffsetY += prevHeight
                    continue
                }
                break
            }
        }
    }

    val onRowDragEnd: () -> Unit = {
        val dragged = draggingId
        if (dragged != null) {
            val type = byId[dragged]?.type
            if (type != null) {
                // 只提交**被拖的那个分组**的顺序 —— 别的组互不影响
                val groupIds = localOrder.filter { byId[it]?.type == type }
                viewModel.reorderCategories(type, groupIds)
            }
        }
        draggingId = null
        dragOffsetY = 0f
        // ⚠️ 不清 localOrder：落库是异步的，清了会让画面闪回旧顺序。
        // 它会在数据库把新顺序送回来时由 LaunchedEffect(categories) 刷新。
    }

    // 手势只在分类 id 变化时重启，但回调必须永远拿到最新的一份
    val currentDragStart by rememberUpdatedState(onRowDragStart)
    val currentDrag by rememberUpdatedState(onRowDrag)
    val currentDragEnd by rememberUpdatedState(onRowDragEnd)

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text(stringResource(R.string.category_management_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "添加分类")
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) { data -> Snackbar(snackbarData = data) } },
    ) { padding ->
        if (categories.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text("暂无分类", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                state = listState,
            ) {
                // Phase 30：按「支出 / 收入」分组渲染
                //
                // 拖拽排序**限定在组内** —— 没有分界的话，用户拖到边界就拖不动了，
                // 会以为功能坏了。标题把两组划开，拖不动时也心知肚明。
                listOf(TransactionType.EXPENSE, TransactionType.INCOME).forEach { groupType ->
                    val group = visibleCategories.filter { it.type == groupType }
                    if (group.isNotEmpty()) {
                        item(key = "header_$groupType") {
                            Text(
                                text = stringResource(
                                    if (groupType == TransactionType.EXPENSE) {
                                        R.string.category_group_expense
                                    } else {
                                        R.string.category_group_income
                                    }
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(group, key = { it.id }) { cat ->
                            val isThisDragging = draggingId == cat.id
                            val translationY = if (isThisDragging) {
                                with(density) { dragOffsetY.toDp() }
                            } else {
                                0.dp
                            }
                            CategoryRow(
                                category = cat,
                                onDelete = { pendingDelete = cat },
                                onEditIcon = { iconEditingFor = cat },
                                onRename = { renameTarget = cat },
                                onChangeColor = { colorEditingFor = cat },
                                onMerge = { mergeSourceFor = cat },
                                isDragging = isThisDragging,
                                translationY = translationY,
                                onDragStart = { currentDragStart(cat) },
                                onDrag = { delta -> currentDrag(delta) },
                                onDragEnd = { currentDragEnd() },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddCategoryDialog(
            // Phase 32 C4：判重按组，所以这里按 type 分组给名字 ——
            // 支出组和收入组分开显示，两个组各有一个「餐饮」是正常用法。
            existingNames = categories
                .groupBy { it.type }
                .mapValues { (_, list) -> list.map { it.name }.toSet() },
            onDismiss = { showAddDialog = false },
            onConfirm = { name, type, iconName, color ->
                viewModel.addCategory(name, type, iconName, color)
                showAddDialog = false
            },
        )
    }

    pendingDelete?.let { cat ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除分类？") },
            text = { Text("确定要删除「${cat.name}」吗？有交易引用时会拒绝。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCategory(cat)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }

    iconEditingFor?.let { cat ->
        IconPickerSheet(
            selectedIconName = cat.iconName,
            onPick = { newName ->
                viewModel.setIcon(cat, newName)
                iconEditingFor = null
            },
            onDismiss = { iconEditingFor = null },
        )
    }

    renameTarget?.let { cat ->
        RenameCategoryDialog(
            initialName = cat.name,
            // 判重按组：只看**同一组**里的分类。
            // 支出组有个「餐饮」、收入组也有个「餐饮」，改其中一个不碍着另一个。
            existingNames = categories
                .filter { it.type == cat.type }
                .map { it.name }
                .toSet(),
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                viewModel.rename(cat, newName)
                renameTarget = null
            },
        )
    }

    colorEditingFor?.let { cat ->
        ColorPickerSheet(
            selectedColor = cat.color,
            onPick = { newColor ->
                viewModel.changeColor(cat, newColor)
                colorEditingFor = null
            },
            onDismiss = { colorEditingFor = null },
        )
    }

    // Phase 30 记账改造：合并分类
    mergeSourceFor?.let { source ->
        // 候选目标：同类型、排除自己（跨类型合并会被数据层拒绝，不如不列）
        val candidates = categories.filter { it.type == source.type && it.id != source.id }
        MergeCategoryDialog(
            source = source,
            candidates = candidates,
            onDismiss = { mergeSourceFor = null },
            onConfirm = { target, renameTargetToSource ->
                viewModel.mergeCategory(source, target, renameTargetToSource)
                mergeSourceFor = null
            },
        )
    }
}

/** 改名轻量对话框：纯输入框 + 确认/取消 */
@Composable
private fun RenameCategoryDialog(
    initialName: String,
    existingNames: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var validationError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名分类") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    // 一改字就撤掉红字 —— 边输边提示的规矩
                    validationError = null
                },
                label = { Text("新名称") },
                singleLine = true,
                isError = validationError != null,
                supportingText = validationError?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    // Phase 32 C4：跟新增分类用同一份规则（core/category/CategoryNaming）——
                    // 改名撞名当场就提示，不用等提交后才被 ViewModel 拦下。
                    val error = CategoryNaming.validateName(
                        raw = name,
                        existingNames = existingNames,
                        selfName = initialName,
                    )
                    if (error != null) {
                        validationError = error
                        return@TextButton
                    }
                    onConfirm(name.trim())
                },
                enabled = name.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}