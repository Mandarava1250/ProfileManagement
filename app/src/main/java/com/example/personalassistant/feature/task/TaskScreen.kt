package com.example.personalassistant.feature.task

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.feature.task.presentation.ChecklistTab
import com.example.personalassistant.feature.task.presentation.ChecklistViewModel
import com.example.personalassistant.feature.task.presentation.TaskViewModel
import com.example.personalassistant.feature.task.presentation.edit.TaskEditScreen
import com.example.personalassistant.feature.task.presentation.edit.TaskEditViewModel
import com.example.personalassistant.feature.task.presentation.components.ChecklistDrawer
import com.example.personalassistant.feature.task.presentation.components.RecordExpenseDialog
import com.example.personalassistant.feature.task.presentation.components.TaskMatrixView
import com.example.personalassistant.feature.task.domain.model.ChecklistView
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskListUseCase
import com.example.personalassistant.navigation.Screen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import com.example.personalassistant.core.ui.components.BigTitleHeader
import com.example.personalassistant.core.ui.components.NewTaskFab
import com.example.personalassistant.core.ui.theme.AppRadii
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.profile.presentation.accountswitcher.AccountSwitcherViewModel
import com.example.personalassistant.feature.task.presentation.activeConditionCount
import com.example.personalassistant.feature.task.presentation.components.FilterEntryButton
import java.time.DayOfWeek
import java.time.LocalDate
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.setValue

/**
 * 清单主页（Phase 17 重构）
 *
 * ## Phase 17 变化：从「双 Tab」到「单页 + 抽屉」
 *
 * 之前顶部有「任务 / 清单」两个子 Tab —— 两套模型两套页面，用户得自己记
 * 「提醒在哪加、金额在哪填」。Phase 16 把模型合并成一套之后，双 Tab 就没必要了：
 *
 * - 顶部只留一个标题（当前视图名）
 * - 左侧抽屉装**智能清单**（收集箱 / 今天 / 最近 7 天 / 全部 / 已完成）
 *   与**用户清单**（自建的归属地，带未完成数徽标）
 * - 内容区统一是清单项列表
 *
 * Phase 10 修复（仍然有效）：FAB 归位到 Scaffold slot —— 外层 AppNavHost 已把
 * BottomBar 的 padding 下传给 NavHost，所以 slot 天然落在底栏之上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskScreen(
    navController: NavHostController,
    checklistViewModel: ChecklistViewModel = hiltViewModel(),
    taskViewModel: TaskViewModel = hiltViewModel(),
    accountSwitcherViewModel: AccountSwitcherViewModel = hiltViewModel(),
) {
    val checklistState by checklistViewModel.uiState.collectAsStateWithLifecycle()
    // 四象限视图用 TaskViewModel 的数据（矩阵 + 显示偏好）
    val taskState by taskViewModel.uiState.collectAsStateWithLifecycle()
    // Phase 19：命名过滤器（抽屉里的「筛选器」段）
    val namedFilters by checklistViewModel.namedFilters.collectAsStateWithLifecycle()
    // Phase 22.6：完成率统计（清单页顶部那张卡片）
    val completionStats by checklistViewModel.completionStats.collectAsStateWithLifecycle()
    // Phase 21：完成带金额的清单项后弹「记一笔？」
    val pendingExpenseTask by checklistViewModel.pendingExpenseTask.collectAsStateWithLifecycle()
    val expenseCategories by checklistViewModel.expenseCategories.collectAsStateWithLifecycle()
    // Phase 18.7 / 18.8：删除后弹「撤销」（子项被提升为顶层时也在文案里说明）
    val deleteNotice by checklistViewModel.deleteNotice.collectAsStateWithLifecycle()
    // Phase 18.6：多选（长按清单项进入）
    val selectedIds by checklistViewModel.selectedIds.collectAsStateWithLifecycle()
    // Phase 31：写操作失败提示（以前被 runCatching 完全吞掉，界面上毫无反应）
    val checklistError by checklistViewModel.error.collectAsStateWithLifecycle()
    val accountState by accountSwitcherViewModel.state.collectAsStateWithLifecycle()
    val currentAccount = accountState.accounts.firstOrNull { it.id == accountState.currentAccountId }
    val accountSubtitle = if (accountState.accounts.size > 1) {
        "记账账户 · 共 ${accountState.accounts.size} 个"
    } else {
        "记账账户"
    }
    val snackbarHostState = remember { SnackbarHostState() }

    // 写失败了要说出来 —— 不然用户点了「添加」以为加上了，其实根本没写进库
    //
    // key 用 [ChecklistError] 整个对象（它带自增 id）：两条一模一样的错误消息
    // 也能各弹一次（只拿文案做 key 会被 StateFlow 去重掉）。
    LaunchedEffect(checklistError) {
        val error = checklistError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(error.message)
        checklistViewModel.clearError()
    }

    // 删了就弹一条 Snackbar，点「撤销」放回去；超时/关闭后这条记录作废
    LaunchedEffect(deleteNotice) {
        val notice = deleteNotice ?: return@LaunchedEffect
        val message = buildString {
            if (notice.items.size == 1) {
                append("已删除「${notice.items.first().title}」")
            } else {
                append("已删除 ${notice.items.size} 项")
            }
            // Phase 18.8：子项没被删，只是被 FK SET NULL 提升成了顶层项 —— 得说清楚
            if (notice.promotedChildCount > 0) {
                append("，${notice.promotedChildCount} 个子项已提升为顶层项")
            }
        }
        // 删除提示只停留 5 秒：超时后立即收起，避免遮挡列表；
        // 5 秒内点「撤销」仍按原有逻辑恢复。
        val result = withTimeoutOrNull(5_000L) {
            snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "撤销",
                duration = SnackbarDuration.Indefinite,
            )
        }
        if (result == SnackbarResult.ActionPerformed) {
            checklistViewModel.undoDelete()
        } else {
            snackbarHostState.currentSnackbarData?.dismiss()
            checklistViewModel.clearDeleteNotice()
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Phase 26：大标题。
    // 多选时标题换成「已选 N 项」—— 多选过程中用户关心的是选了几个。
    val title = if (selectedIds.isNotEmpty()) {
        "已选 ${selectedIds.size} 项"
    } else {
        when (val view = checklistState.currentView) {
            is ChecklistView.Quadrant -> "四象限"
            else -> view.let {
                checklistState.currentTitle.ifBlank {
                    stringResource(id = com.example.personalassistant.R.string.tab_tasks)
                }
            }
        }
    }

    // 副标题：日期 · 星期 · 近 7 天完成率。
    //
    // 口径是「近 7 天」（ObserveCompletionStatsUseCase 的默认窗口就是 7 天），
    // 不能写成「本周」—— 跨周的那几天算不进来，数字会跟用户预期对不上。
    val subtitle = buildString {
        append(DateUtils.formatDate(System.currentTimeMillis()))
        append(" · ")
        append(weekdayLabel(LocalDate.now().dayOfWeek))
        if (!completionStats.isEmpty) {
            append(" · 近 7 天完成率 ${completionStats.completionPercent}%")
        }
    }

    // Phase 26：筛选面板的开关提到 TaskScreen ——
    // 筛选入口按钮跟着大标题搬到了右上角，面板开关状态跟着按钮走。
    var showFilterSheet by remember { mutableStateOf(false) }
    var showNewTaskSheet by remember { mutableStateOf(false) }
    var newTaskSession by remember { mutableStateOf(0) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ChecklistDrawer(
                currentView = checklistState.currentView,
                lists = checklistState.lists,
                smartListCounts = checklistState.smartListCounts,
                accountName = currentAccount?.name.orEmpty(),
                accountSubtitle = accountSubtitle,
                avatarUri = currentAccount?.avatarUri,
                onSelect = { view ->
                    checklistViewModel.selectView(view)
                    scope.launch { drawerState.close() }
                },
                onCreateList = { name -> checklistViewModel.createList(name) },
                onRenameList = { id, name -> checklistViewModel.renameList(id, name) },
                onDeleteList = { id ->
                    checklistViewModel.deleteList(
                        id = id,
                        // 任务移到收集箱，不连带删除 —— 用户的东西不该悄悄消失
                        strategy = DeleteTaskListUseCase.DeleteStrategy.MOVE_TASKS_TO_INBOX,
                    )
                },
                // ===== Phase 19：筛选器 =====
                namedFilters = namedFilters,
                onApplyNamedFilter = { filter ->
                    checklistViewModel.applyNamedFilter(filter)
                    scope.launch { drawerState.close() }
                },
                onDeleteNamedFilter = { name -> checklistViewModel.deleteNamedFilter(name) },
                onSaveNamedFilter = { name -> checklistViewModel.saveNamedFilter(name) },
                // Phase 23：习惯页入口
                onOpenHabits = {
                    scope.launch { drawerState.close() }
                    navController.navigate(Screen.Habits.route)
                },
            )
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                BigTitleHeader(
                    title = title,
                    subtitle = subtitle,
                    navigationIcon = {
                        // 抽屉入口 —— 清单页的核心导航，不能删。
                        // 44dp 圆形触达区 + 20dp 图标，跟右上角动作按钮同一套语言。
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable { scope.launch { drawerState.open() } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = "打开清单抽屉",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    actions = {
                        // Phase 34：这枚放大镜改成「搜索所有任务」——
                        // 任务页顶栏放任务自己的搜索更顺手（结果按最近更新排序）。
                        //
                        // 全局搜索**没有丢**：入口保留在「我」页（MeScreen.kt）。
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable { navController.navigate(Screen.TaskSearch.route) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "搜索任务",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        // 筛选入口：徽标数字 = 当前生效的筛选条件条数。
                        FilterEntryButton(
                            activeCount = checklistState.filter.activeConditionCount(),
                            contentDescription = "筛选",
                            onClick = { showFilterSheet = true },
                        )
                    },
                )
            },
            floatingActionButton = {
                NewTaskFab(onClick = {
                    newTaskSession++
                    showNewTaskSheet = true
                })
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                // 四象限视图：换排布，不是筛选 —— 数据来自 TaskViewModel
                if (checklistState.currentView == ChecklistView.Quadrant) {
                    TaskMatrixView(
                        matrix = taskState.matrix,
                        displayPreferences = taskState.displayPreferences,
                        onToggleComplete = taskViewModel::toggleComplete,
                        onClickTask = { id -> navController.navigate(Screen.DetailTask.build(id)) },
                        onDelete = taskViewModel::deleteTask,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ChecklistTab(
                    state = checklistState,
                    onToggleComplete = checklistViewModel::toggleComplete,
                    onDelete = checklistViewModel::deleteItem,
                    onAdd = checklistViewModel::addItem,
                    onEditItem = { item ->
                        navController.navigate(Screen.EditTask.build(item.id))
                    },
                    onAddSubTask = checklistViewModel::addSubTask,
                    onCategoryFilterChange = checklistViewModel::setCategoryFilter,
                    onTagFilterChange = checklistViewModel::setTagFilter,
                    onGroupChange = checklistViewModel::setGroup,
                    onSortChange = checklistViewModel::setSort,
                    onResetFilter = checklistViewModel::resetFilter,
                    modifier = Modifier.fillMaxSize(),
                    // Phase 26：筛选面板的开关在 TaskScreen，
                    // 因为筛选入口按钮跟着大标题搬到了右上角。
                    showFilterSheet = showFilterSheet,
                    onDismissFilterSheet = { showFilterSheet = false },
                    // Phase 22.6：完成率卡片
                    // ===== Phase 18.6：多选 + 批量操作 =====
                    selectedIds = selectedIds,
                    onToggleSelect = checklistViewModel::toggleSelection,
                    onClearSelection = checklistViewModel::clearSelection,
                    onBatchSetDueDate = checklistViewModel::batchSetDueDate,
                    onBatchSetPriority = checklistViewModel::batchSetPriority,
                    onBatchMoveToList = checklistViewModel::batchMoveToList,
                    onBatchAttachTag = checklistViewModel::batchAttachTag,
                    onBatchCreateTag = checklistViewModel::batchCreateAndAttachTag,
                    onBatchDelete = checklistViewModel::batchDelete,
                    // ===== Phase 24：左滑 / 右滑单条操作 =====
                    onSetDueDate = checklistViewModel::setItemDueDate,
                    onMoveToList = checklistViewModel::moveItemToList,
                    onSetPinned = checklistViewModel::setItemPinned,
                    )
                }

                // Phase 21：完成带金额的清单项后弹「记一笔？」
                pendingExpenseTask?.let { task ->
                    RecordExpenseDialog(
                        task = task,
                        categories = expenseCategories,
                        onConfirm = { categoryId ->
                            checklistViewModel.confirmExpense(categoryId)
                        },
                        onDismiss = checklistViewModel::dismissExpense,
                    )
                }
            }
        }
    }

    if (showNewTaskSheet) {
        val sheetViewModel: TaskEditViewModel = hiltViewModel(key = "new-task-$newTaskSession")
        ModalBottomSheet(
            onDismissRequest = { showNewTaskSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Box(Modifier.fillMaxWidth().imePadding()) {
                Box(Modifier.fillMaxWidth().height(260.dp)) {
                    TaskEditScreen(
                        taskId = -1L,
                        onBack = { showNewTaskSheet = false },
                        inModalSheet = true,
                        viewModel = sheetViewModel,
                        onOpenFullScreen = {
                            showNewTaskSheet = false
                            navController.navigate(Screen.EditTask.build(-1L))
                        },
                        onOpenSettings = {
                            showNewTaskSheet = false
                            navController.navigate(Screen.TaskTemplateSettings.route)
                        },
                    )
                }
            }
        }
    }
}

/** 星期几（中文）—— 大标题副标题用。 */
private fun weekdayLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}
