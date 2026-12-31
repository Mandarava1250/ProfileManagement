package com.example.personalassistant.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.BigTitleHeader
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.core.ui.components.SectionCaption
import com.example.personalassistant.core.ui.components.UnderlineTabs
import com.example.personalassistant.feature.settings.sections.AppSettingsSection
import com.example.personalassistant.feature.settings.sections.CalendarSection
import com.example.personalassistant.feature.settings.sections.ChecklistSection
import com.example.personalassistant.feature.settings.sections.FinanceSection
import com.example.personalassistant.feature.settings.sections.MeSettingsSection
import com.example.personalassistant.feature.settings.sections.TaskSection
import com.example.personalassistant.feature.settings.sections.TaskContentSection
import com.example.personalassistant.feature.settings.sections.TimetableSection
import com.example.personalassistant.navigation.Screen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * “更多 → 设置”保留原有汇总形式，直接呈现全部模块与应用级设置。
 *
 * 各模块设置页复用同一组 Content 与仓库，因此汇总页和独立页会实时同步。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavHostController,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var selectedSectionIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            scope.launch { snackbarHostState.showSnackbar(it) }
            viewModel.dismissStatusMessage()
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { selectedSectionIndex = it.coerceIn(0, SETTINGS_SECTION_TITLES.lastIndex) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            BigTitleHeader(
                title = stringResource(R.string.settings_title),
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SettingsNavBar(
                selectedIndex = selectedSectionIndex,
                onSelect = { index ->
                    scope.launch { listState.animateScrollToItem(index) }
                },
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
            ) {
                item(key = "section_timetable") {
                    TimetableSection(navController = navController)
                    Spacer(Modifier.height(24.dp))
                }
                item(key = "section_task") {
                    Column {
                        TaskSection(
                            onOpenTemplateSettings = {
                                navController.navigate(Screen.TaskTemplateSettings.route)
                            },
                            onOpenModuleSettings = {
                                navController.navigate(Screen.TaskModuleSettings.route)
                            },
                        )
                        Spacer(Modifier.height(16.dp))
                        TaskContentSection(snackbarHostState = snackbarHostState)
                        Spacer(Modifier.height(16.dp))
                        ChecklistSection()
                        Spacer(Modifier.height(16.dp))
                        SectionCaption("习惯")
                        HabitSettingsContent(
                            snackbarHostState = snackbarHostState,
                            onOpenHabits = { navController.navigate(Screen.Habits.route) },
                        )
                        GroupEntryRow(
                            title = "进入习惯设置页",
                            value = "只显示习惯模块设置",
                            valueMuted = true,
                            onClick = { navController.navigate(Screen.HabitModuleSettings.route) },
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
                item(key = "section_finance") {
                    Column {
                        FinanceSettingsContent(
                            navController = navController,
                            snackbarHostState = snackbarHostState,
                            viewModel = viewModel,
                            handleStatusMessage = false,
                        )
                        GroupEntryRow(
                            title = "进入记账设置页",
                            value = "只显示记账模块设置",
                            valueMuted = true,
                            onClick = { navController.navigate(Screen.FinanceModuleSettings.route) },
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
                item(key = "section_calendar") {
                    Column {
                        CalendarSettingsContent(
                            snackbarHostState = snackbarHostState,
                            viewModel = viewModel,
                            handleStatusMessage = false,
                        )
                        GroupEntryRow(
                            title = "进入日历设置页",
                            value = "只显示日历模块设置",
                            valueMuted = true,
                            onClick = { navController.navigate(Screen.CalendarModuleSettings.route) },
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
                item(key = "section_profile") {
                    Column {
                        SectionCaption("我")
                        MeSettingsSection(
                            onOpenGpaRule = { navController.navigate(Screen.EditGpaRule.route) },
                            onOpenProfile = { navController.navigate(Screen.Me.route) },
                        )
                        GroupEntryRow(
                            title = "进入我的设置页",
                            value = "只显示我的模块设置",
                            valueMuted = true,
                            onClick = { navController.navigate(Screen.MeModuleSettings.route) },
                        )
                        Spacer(Modifier.height(24.dp))
                        SectionCaption("应用与数据")
                        AppSettingsContent(
                            navController = navController,
                            snackbarHostState = snackbarHostState,
                            viewModel = viewModel,
                            handleStatusMessage = false,
                        )
                        GroupEntryRow(
                            title = "进入应用与数据页",
                            value = "只显示应用级设置",
                            valueMuted = true,
                            onClick = { navController.navigate(Screen.AppSettings.route) },
                        )
                    }
                }
            }
        }
    }
}

private val SETTINGS_SECTION_TITLES = listOf("课表", "任务", "记账", "日历", "我的")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsNavBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    UnderlineTabs(
        tabs = SETTINGS_SECTION_TITLES,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
    )
}
