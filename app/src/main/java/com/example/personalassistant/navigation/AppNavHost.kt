package com.example.personalassistant.navigation

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import android.util.Log
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.theme.AppRadii
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.feature.calendar.CalendarScreen
import com.example.personalassistant.feature.calendar.presentation.CalendarScreenMode
import com.example.personalassistant.feature.calendar.presentation.CalendarViewModel
import com.example.personalassistant.feature.finance.FinanceScreen
import com.example.personalassistant.feature.finance.presentation.budget.BudgetScreen
import com.example.personalassistant.feature.finance.presentation.category.CategoryManagementScreen
import com.example.personalassistant.feature.globalsearch.domain.model.GlobalSearchHitType
import com.example.personalassistant.feature.globalsearch.presentation.GlobalSearchScreen
import com.example.personalassistant.feature.habit.presentation.HabitScreen
import com.example.personalassistant.feature.me.MeScreen
import com.example.personalassistant.feature.me.presentation.GpaRuleEditScreen
import com.example.personalassistant.feature.settings.SettingsScreen
import com.example.personalassistant.feature.settings.AppSettingsScreen
import com.example.personalassistant.feature.settings.CalendarModuleSettingsScreen
import com.example.personalassistant.feature.settings.FinanceModuleSettingsScreen
import com.example.personalassistant.feature.settings.HabitModuleSettingsScreen
import com.example.personalassistant.feature.settings.MeModuleSettingsScreen
import com.example.personalassistant.feature.settings.TaskModuleSettingsScreen
import com.example.personalassistant.feature.settings.TaskTemplateSettingsScreen
import com.example.personalassistant.feature.settings.appearance.AppearanceScreen
import com.example.personalassistant.feature.settings.backup.BackupPreviewScreen
import com.example.personalassistant.feature.task.TaskScreen
import com.example.personalassistant.feature.task.presentation.detail.TaskDetailScreen
import com.example.personalassistant.feature.task.presentation.edit.TaskEditScreen
import com.example.personalassistant.feature.task.presentation.edit.TaskEditViewModel
import com.example.personalassistant.feature.task.presentation.search.TaskSearchScreen
import com.example.personalassistant.feature.task.presentation.util.LocalTaskCategories
import com.example.personalassistant.feature.task.presentation.util.TaskCategoriesViewModel
import com.example.personalassistant.feature.timetable.TimetableScreen
import com.example.personalassistant.feature.timetable.presentation.edit.CourseEditScreen
import com.example.personalassistant.feature.timetable.presentation.record.CourseRecordScreen
import com.example.personalassistant.feature.timetable.presentation.settings.TimetableSettingsScreen
import com.example.personalassistant.feature.timetable.presentation.ticktick.TickTickImportScreen

/**
 * 全局导航图（Phase 14：底栏 4 Tab + 「更多」面板）
 *
 * 各 Screen 的详细实现位于 feature/<module>/presentation/ 目录下
 *
 * **底栏结构**
 * - 4 个高频功能 Tab：日历 / 任务 / 课表 / 记账，图标 + 文字标签常显
 * - 第 5 个位置：「更多」→ 在底栏上方弹出 ModalBottomSheet，里面是「我」和「设置」
 * - 「我」「设置」不再是 Tab，但**路由保留**（deeplink 白名单里的 me / settings 仍然有效）
 *
 * **底栏可见性**
 * 底栏在这 6 个 route 上都显示（4 个 Tab + 我 + 设置）。
 * 从「更多」进入「我」「设置」后底栏还在，用户可以直接切走 ——
 * 这是 Phase 13 之前就存在的坑（「我」是 Tab 时底栏判定用 BottomTab.entries，
 * 一旦「我」「设置」移出 BottomTab，这条判定就会让底栏消失）。
 *
 * **通知 deeplink 处理（plan 8final §2.1 v2）**：
 * - [pendingNavRoute] 由 [com.example.personalassistant.MainActivity] 写入
 * - `LaunchedEffect(pendingNavRoute)` 监听值变化 → 校验 → `navController.navigate`
 * - **route 白名单**：见 [DeepLinkRoutes.isKnownRoute] —— 只接受已注册的 [Screen] 路由，
 *   带 id 的路由还会校验 id 必须是 > 0 的整数，防止恶意/损坏 Intent 跳到非法路径
 * - 无论校验通过与否，`pendingNavRoute` 都会被消费掉，避免同一个非法 route 反复重试
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavHost(pendingNavRoute: MutableState<String?>? = null) {
    val context = LocalContext.current
    val restoredStartRoute = remember { MainRouteStore.load(context) }
    // 日历三视图共享的 ViewModel —— 挂在 NavHost（Activity）作用域上，
    // 所以「日 / 周 / 月」切来切去，「选中日」不会丢。
    val calendarViewModel: CalendarViewModel = hiltViewModel()

    // Phase 34：全部分类（含用户自建的）—— 往下所有页面都能读到。
    //
    // 分类被改（新建 / 改名 / 删除 / 改色）时这一份会自动更新，
    // 下面五个读分类的地方（筛选面板 ×2 / 清单项编辑 / 分类竖条 / 日历任务块）跟着变。
    //
    // 挂在 NavHost（Activity）作用域 —— 与 [calendarViewModel] 同一套做法。
    val taskCategoriesViewModel: TaskCategoriesViewModel = hiltViewModel()
    val taskCategories by taskCategoriesViewModel.categories.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    LaunchedEffect(currentRoute) {
        currentRoute?.takeIf(::isTopLevelRoute)?.let { MainRouteStore.save(context, it) }
    }

    val showBottomBar = isBottomBarRoute(currentRoute)

    // 「更多」面板的开关状态。放这里而不是底栏组件内部，
    // 是因为 ModalBottomSheet 要渲染在 Scaffold 内容层之上，不能塞进 bottomBar slot。
    var showMoreSheet by rememberSaveable { mutableStateOf(false) }
    if (showMoreSheet) {
        BackHandler { showMoreSheet = false }
    }

    // ⚠️ 通知深链被拒绝时的提示通道。
    //
    // 为什么挂在 NavHost 这一层：Snackbar 要在**当前可见页**上方显示，
    // 而深链被拒时可能根本没进任何目标页 —— 放在 NavHost 的 Scaffold 上，
    // 无论用户当时停在哪个 Tab，提示都看得见。
    val snackbarHostState = remember { SnackbarHostState() }

    // Phase 31 第五批：跨屏提示通道。
    //
    // 为什么需要它：有些提示发生在**页面即将消失**的时刻——
    // 例如「深链指向的任务不存在」，页面马上要退回去，
    // 而它自己的 Snackbar 是本屏的 —— 一退就没了。
    val snackbarMessenger = remember { SnackbarMessenger() }
    LaunchedEffect(snackbarMessenger) {
        snackbarMessenger.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    // === 通知 deeplink 消费：监听 pendingNavRoute，命中白名单则 navigate ===
    val pendingRoute = pendingNavRoute?.value
    LaunchedEffect(pendingRoute) {
        val route = pendingRoute ?: return@LaunchedEffect
        try {
            if (!DeepLinkRoutes.isKnownRoute(route)) {
                Log.w(TAG, "拒绝未知的通知深链路由：$route")
                // ⚠️ 不能只打日志 —— 用户点的是一条通知，
                // 什么都不发生的话，他只会觉得「这 App 卡了」。
                snackbarHostState.showSnackbar("这条通知已失效")
                return@LaunchedEffect
            }
            runCatching {
                navController.navigate(route) {
                    // 保留 BottomBar 起始栈（让用户能 navigate 回去），不 saveState 避免与 BottomBar 状态冲突
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = false
                        inclusive = false
                    }
                    launchSingleTop = true
                }
            }.onFailure { error ->
                // 路由形态合法但目标页不存在 / 参数解析失败时不能把 App 带崩
                Log.e(TAG, "通知深链跳转失败：$route", error)
                snackbarHostState.showSnackbar("这条通知打不开了")
            }
        } finally {
            // 无论校验通过与否、跳转成功与否，都要把 pendingNavRoute 消费掉 ——
            // 否则这个值会一直留着，每次重组都重新尝试一次（非法 route 会被反复拒绝）。
            pendingNavRoute?.value = null
        }
    }

    val onNavigateMore: (String) -> Unit = { route ->
        showMoreSheet = false
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = false
                inclusive = false
            }
            launchSingleTop = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                AppBottomBar(
                    navController = navController,
                    currentRoute = currentRoute,
                    onMoreClick = { showMoreSheet = !showMoreSheet },
                    moreExpanded = showMoreSheet,
                )
            }
        }
    ) { innerPadding ->
        // Phase 10 修复：把外层 Scaffold 的 padding（包含 BottomBar 高度）真正下传给 NavHost。
        // 之前写的是 `Modifier.padding(PaddingValues())`（空值），导致 NavHost 区域延伸到
        // 屏幕底部、与 BottomBar 重叠，内层各页的 FAB（课表 / 任务）都被 BottomBar 盖住。
        CompositionLocalProvider(
            LocalSnackbarMessenger provides snackbarMessenger,
            // Phase 34：全部分类往下传（筛选面板 / 分类竖条 / 日历任务块都要读）
            LocalTaskCategories provides taskCategories,
        ) {
            NavHost(
                navController = navController,
                // Phase 14：首屏改为日历 —— 日历的「日」视图就是「今日」，符合今日优先的思路
                startDestination = restoredStartRoute,
                modifier = Modifier.padding(innerPadding),
            ) {
                // === 4 个主 Tab + 「我」「设置」（后两者从更多面板进入）===
                // Phase 27：日历三视图都是顶层路由，共享 Activity 作用域的 ViewModel。
                // 共享 → 切视图不丢「选中日」；顶层 → 返回键不会把栈底弹空。
                composable(Screen.CalendarDay.route) {
                    CalendarScreen(navController, CalendarScreenMode.DAY, calendarViewModel)
                }
                composable(Screen.CalendarWeek.route) {
                    CalendarScreen(navController, CalendarScreenMode.WEEK, calendarViewModel)
                }
                composable(Screen.CalendarMonth.route) {
                    CalendarScreen(navController, CalendarScreenMode.MONTH, calendarViewModel)
                }
                composable(BottomTab.Tasks.screen.route) { TaskScreen(navController) }
                composable(BottomTab.Timetable.screen.route) { TimetableScreen(navController) }
                composable(BottomTab.Finance.screen.route) { FinanceScreen(navController) }
                composable(Screen.Me.route) { MeScreen(navController) }
                composable(Screen.Settings.route) { SettingsScreen(navController) }
                composable(Screen.TaskModuleSettings.route) {
                    TaskModuleSettingsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenTemplateSettings = {
                            navController.navigate(Screen.TaskTemplateSettings.route)
                        },
                    )
                }
                composable(Screen.FinanceModuleSettings.route) {
                    FinanceModuleSettingsScreen(
                        navController = navController,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Screen.CalendarModuleSettings.route) {
                    CalendarModuleSettingsScreen(onBack = { navController.popBackStack() })
                }
                composable(Screen.HabitModuleSettings.route) {
                    HabitModuleSettingsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenHabits = { navController.navigate(Screen.Habits.route) },
                    )
                }
                composable(Screen.MeModuleSettings.route) {
                    MeModuleSettingsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenGpaRule = { navController.navigate(Screen.EditGpaRule.route) },
                        onOpenProfile = { navController.navigate(Screen.Me.route) },
                    )
                }
                composable(Screen.AppSettings.route) {
                    AppSettingsScreen(
                        navController = navController,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Screen.TaskTemplateSettings.route) {
                    TaskTemplateSettingsScreen(onBack = { navController.popBackStack() })
                }

                // === 二级页面 ===

                // === Phase 2 课表编辑页 ===
                composable(
                    route = Screen.EditCourse.route,
                    arguments = listOf(navArgument(Screen.EditCourse.ARG_COURSE_ID) {
                        type = NavType.LongType
                        defaultValue = -1L
                    }),
                ) { entry ->
                    val courseId = entry.arguments?.getLong(Screen.EditCourse.ARG_COURSE_ID) ?: -1L
                    CourseEditScreen(
                        courseId = courseId,
                        onBack = { navController.popBackStack() },
                        onOpenRecords = { id -> navController.navigate(Screen.CourseRecords.build(id)) },
                    )
                }

                // === Phase 30：成绩记录页（某门课的全部成绩）===
                composable(
                    route = Screen.CourseRecords.route,
                    arguments = listOf(navArgument(Screen.CourseRecords.ARG_COURSE_ID) {
                        type = NavType.LongType
                        defaultValue = -1L
                    }),
                ) { entry ->
                    val courseId = entry.arguments?.getLong(Screen.CourseRecords.ARG_COURSE_ID) ?: -1L
                    CourseRecordScreen(
                        courseId = courseId,
                        onBack = { navController.popBackStack() },
                    )
                }

                // === Phase 3 任务编辑页 ===
                composable(
                    route = Screen.EditTask.route,
                    arguments = listOf(
                        navArgument(Screen.EditTask.ARG_TASK_ID) {
                            type = NavType.LongType
                            defaultValue = -1L
                        },
                        // Phase 33：日历带过来的选中日期（新建日程时预填）
                        navArgument(Screen.EditTask.ARG_DATE) {
                            type = NavType.LongType
                            defaultValue = -1L
                        },
                    ),
                ) { entry ->
                    val taskId = entry.arguments?.getLong(Screen.EditTask.ARG_TASK_ID) ?: -1L
                    val initialDate = entry.arguments?.getLong(Screen.EditTask.ARG_DATE) ?: -1L
                    val editTaskViewModel: TaskEditViewModel = hiltViewModel()
                    if (taskId <= 0L && initialDate >= 0L) {
                        LaunchedEffect(taskId, initialDate) {
                            editTaskViewModel.setInitialNewTaskDate(initialDate)
                        }
                    }
                    TaskEditScreen(
                        taskId = taskId,
                        onBack = { navController.popBackStack() },
                        viewModel = editTaskViewModel,
                        onOpenSettings = {
                            navController.navigate(Screen.TaskTemplateSettings.route)
                        },
                    )
                }

                // === Phase 6b 任务详情页 ===
                composable(
                    route = Screen.DetailTask.route,
                    arguments = listOf(navArgument(Screen.DetailTask.ARG_TASK_ID) {
                        type = NavType.LongType
                        defaultValue = -1L
                    }),
                ) { entry ->
                    val taskId = entry.arguments?.getLong(Screen.DetailTask.ARG_TASK_ID) ?: -1L
                    TaskDetailScreen(
                        taskId = taskId,
                        onBack = { navController.popBackStack() },
                        onEdit = { id -> navController.navigate(Screen.EditTask.build(id)) },
                    )
                }

                // === Phase 8 Sub-step 1 日程编辑页（plan 8final 补完：之前未注册导致 GlobalSearch 跳不过去）===
                composable(
                    route = Screen.EditEvent.route,
                    arguments = listOf(navArgument(Screen.EditEvent.ARG_EVENT_ID) {
                        type = NavType.LongType
                        defaultValue = -1L
                    }),
                ) { entry ->                val eventId = entry.arguments?.getLong(Screen.EditEvent.ARG_EVENT_ID) ?: -1L
                    com.example.personalassistant.feature.calendar.presentation.edit.EventEditScreen(
                        eventId = eventId,
                        onBack = { navController.popBackStack() },
                        onOpenInCalendar = {
                            // Phase 15 P0-1.1：统一走 navigateToTab —— 顺带把二级页一并弹掉，
                            // 栈里只剩「起点 + 日历」，底栏选中态也跟着回到日历
                            navController.navigateToTab(Screen.CalendarDay.route)
                        },
                    )
                }

                // === Phase 8 Sub-step 3 全局搜索 ===
                composable(Screen.GlobalSearch.route) {
                    GlobalSearchScreen(
                        onBack = { navController.popBackStack() },
                        onHitClick = { hit ->
                            // 根据命中类型跳转对应详情页
                            when (hit.type) {
                                GlobalSearchHitType.TASK ->
                                    navController.navigate(Screen.DetailTask.build(hit.entityId))
                                GlobalSearchHitType.EVENT ->
                                    navController.navigate(Screen.EditEvent.build(hit.entityId))
                                GlobalSearchHitType.COURSE ->
                                    navController.navigate(Screen.EditCourse.build(hit.entityId))
                                GlobalSearchHitType.TRANSACTION -> {
                                    // 流水没有专门详情页，先回到 Finance Tab（占位）
                                    // Phase 15 P0-1.1：走 navigateToTab，栈行为与底栏点击一致
                                    navController.navigateToTab(Screen.Finance.route)
                                }
                                // Phase 30：习惯 / 清单 / 标签 / 分类 都没有独立详情页，
                                // 跳到「能看见它」的那个页面 —— 用户点搜索结果是为了找到它，不是为了看一个 id。
                                GlobalSearchHitType.HABIT ->
                                    navController.navigate(Screen.Habits.route)
                                GlobalSearchHitType.TASK_LIST ->
                                    navController.navigateToTab(Screen.Tasks.route)
                                GlobalSearchHitType.TAG ->
                                    navController.navigateToTab(Screen.Tasks.route)
                                GlobalSearchHitType.FINANCE_CATEGORY ->
                                    navController.navigate(Screen.FinanceCategory.route)
                                GlobalSearchHitType.EVENT_CATEGORY ->
                                    navController.navigateToTab(Screen.CalendarDay.route)
                            }
                        },
                    )
                }

                // === Phase 34：搜索所有任务（结果按最近更新排序）===
                composable(Screen.TaskSearch.route) {
                    TaskSearchScreen(
                        onBack = { navController.popBackStack() },
                        onTaskClick = { id ->
                            navController.navigate(Screen.DetailTask.build(id))
                        },
                    )
                }

                // === Phase 8 Sub-step 4'（plan 8f'）：备份预览 + 三档策略导入 ===
                composable(Screen.BackupPreview.route) {
                    BackupPreviewScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                // === Phase 11：课表设置（学期编辑 + 课时表编辑）===
                composable(Screen.TimetableSettings.route) {
                    TimetableSettingsScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                // === Phase 29：滴答清单导入 ===
                //
                // 入口在课表页右上角的「导入课表」按钮 —— 选了 JSON、预览、勾选都在本页完成。
                composable(Screen.TickTickImport.route) {
                    TickTickImportScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                // === Phase 12：GPA 规则编辑（学校定制）===
                composable(Screen.EditGpaRule.route) {
                    GpaRuleEditScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                // === Phase 14：外观设置（主题模式 / 主题色 / 背景）===
                composable(Screen.Appearance.route) {
                    AppearanceScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                // === Phase 13：记账子页（独立 route）===
                //
                // 这两页在记账页里本来是「同页替换」/「底部弹窗」，
                // 设置页要放入口时跳不过去 —— 弹窗不是导航目的地。
                // 提成独立 route 后两边共用同一套实现：
                //  - 分类管理：记账页仍走原来的同页替换，设置页跳过来是独立页
                //  - 预算设置：记账页仍用底部弹窗，设置页跳过来是整页
                composable(Screen.FinanceCategory.route) {
                    CategoryManagementScreen(onBack = { navController.popBackStack() })
                }
                composable(Screen.FinanceBudget.route) {
                    BudgetScreen(onBack = { navController.popBackStack() })
                }

                // === Phase 23：习惯打卡 ===
                //
                // 入口在清单抽屉（feature/task 的 ChecklistDrawer）里 ——
                // 那一行由主代理接 HabitDrawerEntry（habit 模块提供，task 模块不依赖 habit 模块）。
                composable(Screen.Habits.route) {
                    HabitScreen(onBack = { navController.popBackStack() })
                }
            }
        }
    }

        // “更多”面板覆盖在底栏上方：不改变 Scaffold 底部内边距，
        // 因此各页的新建按钮保持原位，只会被面板覆盖，不会随菜单升降而移位。
        if (showMoreSheet) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 56.dp),
            ) {
                MoreMenu(
                    onNavigate = onNavigateMore,
                    currentRoute = currentRoute,
                )
                HorizontalDivider(color = LocalAppSurfaces.current.divider)
            }
        }
    }

}

/**
 * 底栏可见的 route 白名单
 *
 * 4 个主 Tab + 「我」+ 「设置」。后两者虽然不再是 Tab，但进入后底栏要留着，
 * 否则用户点进「我」就找不到返回主界面的路（系统返回键能退，但视觉上没有出口）。
 *
 * Phase 14 阶段七：改成 internal 并配一个 [isBottomBarRoute]，
 * 让 JVM 单测（BottomBarRoutesTest）能直接断言这张白名单，
 * 而不是把实现复制到测试里（复制出来的版本迟早会漂移）。
 */
internal val BOTTOM_BAR_ROUTES = setOf(
    // 日历三视图都在白名单里 —— 日 / 周 / 月三个视图都常驻底栏
    Screen.CalendarDay.route,
    Screen.CalendarWeek.route,
    Screen.CalendarMonth.route,
    Screen.Tasks.route,
    Screen.Timetable.route,
    Screen.Finance.route,
    Screen.Me.route,
    Screen.Settings.route,
)

/**
 * 某个 route 要不要显示底栏。
 *
 * - null（还没有 back stack entry）/ 空串 → false
 * - 命中 [BOTTOM_BAR_ROUTES] → true
 */
internal fun isBottomBarRoute(route: String?): Boolean =
    route != null && route in BOTTOM_BAR_ROUTES

/**
 * 底部导航栏：4 个功能 Tab + 「更多」
 *
 * Phase 14：文字标签**常显**（alwaysShowLabel = true）。
 * 4 项每格 90dp，11sp 的两个汉字（20dp）绰绰有余，不用再靠猜图标区分。
 */
@Composable
internal fun AppBottomBar(
    navController: NavHostController,
    currentRoute: String?,
    onMoreClick: () -> Unit,
    moreExpanded: Boolean = false,
) {
    // 跳转回调 remember 成稳定实例 —— 底栏 item 才能在参数没变时跳过重组
    val onNavigateToTab: (String) -> Unit = remember(navController) {
        { route: String -> navController.navigateToTab(route) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        HorizontalDivider(color = LocalAppSurfaces.current.divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomTab.entries.forEach { tab ->
                BottomTabItem(
                    tab = tab,
                    currentRoute = currentRoute,
                    onNavigateToTab = onNavigateToTab,
                )
            }

            // 第 5 个位置：「更多」
            MoreTabItem(
                selected = moreExpanded || currentRoute == Screen.Me.route || currentRoute == Screen.Settings.route,
                onClick = onMoreClick,
            )
        }
    }
}

/**
 * 底栏单个 Tab。
 *
 * 抽成独立 Composable：入参只有 enum / String? / 函数，都是稳定类型，
 * 底栏因为别的原因重组时，只要 route 没变就能整段跳过。
 * 视觉与结构参数与原先写在 [AppBottomBar] 里时完全一致。
 */
@Composable
private fun RowScope.BottomTabItem(
    tab: BottomTab,
    currentRoute: String?,
    onNavigateToTab: (String) -> Unit,
) {
    // 选中态按 Tab 涵盖的**所有**路由判定 —— 日历 Tab 有日 / 周 / 月三条路由，
    // 站在周视图里时「日历」图标同样要亮。
    val selected = currentRoute != null && currentRoute in tab.routes
    NavigationIconCell(
        icon = if (selected) tab.selectedIcon else tab.icon,
        contentDescription = stringResource(tab.labelRes),
        selected = selected,
        onClick = {
            // 不按「已选中」跳过 —— 站在周 / 月视图时点「日历」也走一次导航，
            // navigateToTab 的 popUpTo(起点) 会把周 / 月弹掉，回到日视图。
            // （跨 Tab 再回来时 restoreState 会恢复上次看的那个视图。）
            onNavigateToTab(tab.screen.route)
        },
    )
}

/** 第一层 / 第二层导航共用的导航项：等分槽位、56dp、图标-only。 */
@Composable
private fun RowScope.NavigationIconCell(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(if (selected) 24.dp else 22.dp),
        )
    }
}

/** 底栏第 5 个位置：「更多」 */
@Composable
private fun RowScope.MoreTabItem(
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationIconCell(
        icon = Icons.Rounded.MoreHoriz,
        contentDescription = stringResource(R.string.tab_more),
        selected = selected,
        onClick = onClick,
    )
}

/** 「更多」面板的快捷入口（图标网格，和参考图 2 一致）。 */
private data class MoreShortcut(
    val icon: ImageVector,
    val title: String,
    val route: String,
)

/** 第二层导航：复用第一层 [NavigationIconCell] 的 56dp 等分图标格式。 */
@Composable
internal fun MoreMenu(
    onNavigate: (String) -> Unit,
    currentRoute: String? = null,
) {
    val shortcuts = listOf(
        MoreShortcut(Icons.Rounded.DoneAll, "习惯", Screen.Habits.route),
        MoreShortcut(Icons.Rounded.Person, stringResource(R.string.tab_me), Screen.Me.route),
        MoreShortcut(Icons.Rounded.Settings, stringResource(R.string.tab_settings), Screen.Settings.route),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shortcuts.forEach { shortcut ->
            NavigationIconCell(
                icon = shortcut.icon,
                contentDescription = shortcut.title,
                selected = currentRoute == shortcut.route,
                onClick = { onNavigate(shortcut.route) },
            )
        }
        repeat(MORE_SLOTS - shortcuts.size) {
            Spacer(Modifier.weight(1f))
        }
    }
}

private const val MORE_SLOTS = 5

/** 局部类型别名，避免引入 androidx.navigation.NavHostController 顶层 import */
private typealias NavHostController = androidx.navigation.NavHostController

/** 日志 tag（通知深链相关） */
private const val TAG = "AppNavHost"

/** 冷启动只恢复任务、课表、记账、日历、我、设置这些根入口，不重放详情或编辑子页。 */
internal fun isTopLevelRoute(route: String?): Boolean = route in setOf(
    Screen.CalendarDay.route,
    Screen.CalendarWeek.route,
    Screen.CalendarMonth.route,
    BottomTab.Tasks.screen.route,
    BottomTab.Timetable.screen.route,
    BottomTab.Finance.screen.route,
    Screen.Me.route,
    Screen.Settings.route,
)

internal object MainRouteStore {
    private const val PREFS = "main_navigation_state"
    private const val KEY_ROUTE = "last_top_level_route"

    fun load(context: Context): String {
        val route = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ROUTE, null)
        return route?.takeIf(::isTopLevelRoute) ?: Screen.CalendarDay.route
    }

    fun save(context: Context, route: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROUTE, route)
            .apply()
    }

    fun clear(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }
}
