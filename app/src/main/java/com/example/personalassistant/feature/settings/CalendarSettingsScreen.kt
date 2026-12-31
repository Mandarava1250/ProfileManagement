package com.example.personalassistant.feature.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.calendar.presentation.CalendarViewModel
import com.example.personalassistant.feature.calendar.presentation.components.CategoryManagementDialog
import com.example.personalassistant.feature.settings.dialogs.EveningTimePickerDialog
import com.example.personalassistant.feature.settings.dialogs.HolidaySyncPromptDialog
import com.example.personalassistant.feature.settings.sections.CalendarSection
import kotlinx.coroutines.launch

@Composable
fun CalendarModuleSettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ModuleSettingsScaffold(
        title = "日历设置",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) {
        CalendarSettingsContent(
            snackbarHostState = snackbarHostState,
            viewModel = viewModel,
        )
    }
}

/** 聚合设置页和日历专用页共用的唯一实现。 */
@Composable
fun CalendarSettingsContent(
    snackbarHostState: SnackbarHostState,
    viewModel: SettingsViewModel = hiltViewModel(),
    handleStatusMessage: Boolean = true,
) {
    val holidayState by viewModel.holidayState.collectAsStateWithLifecycle()
    val syncPromptYear by viewModel.syncPromptYear.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val calendarViewModel: CalendarViewModel = hiltViewModel()
    val eventCategories by calendarViewModel.eventCategories.collectAsStateWithLifecycle()
    val showCategoryManager by calendarViewModel.showCategoryManager.collectAsStateWithLifecycle()
    val categoryManagerError by calendarViewModel.categoryManagerError.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showEveningTimePicker by remember { mutableStateOf(false) }

    if (handleStatusMessage) {
        LaunchedEffect(statusMessage) {
            statusMessage?.let {
                scope.launch { snackbarHostState.showSnackbar(it) }
                viewModel.dismissStatusMessage()
            }
        }
    }

    CalendarSection(
        holidayState = holidayState,
        onAvoidEnabledChange = viewModel::setHolidayAvoidEnabled,
        onEveningEnabledChange = viewModel::setHolidayEveningEnabled,
        onPickEveningTime = { showEveningTimePicker = true },
        onSyncHolidays = viewModel::triggerHolidaySync,
    )

    GroupEntryRow(
        title = "日历分类管理",
        value = "自定义日程分类、图标与颜色",
        valueMuted = true,
        icon = {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
        },
        onClick = calendarViewModel::openCategoryManager,
    )

    if (showCategoryManager) {
        CategoryManagementDialog(
            categories = eventCategories,
            onDismiss = calendarViewModel::closeCategoryManager,
            onUpsert = { calendarViewModel.upsertCategory(it) },
            onDelete = { calendarViewModel.deleteCategory(it) },
            errorMessage = categoryManagerError,
            onClearError = calendarViewModel::clearCategoryManagerError,
        )
    }

    if (showEveningTimePicker) {
        EveningTimePickerDialog(
            initialHour = holidayState.eveningHour,
            initialMinute = holidayState.eveningMinute,
            onConfirm = { hour, minute ->
                viewModel.setHolidayEveningTime(hour, minute)
                showEveningTimePicker = false
            },
            onDismiss = { showEveningTimePicker = false },
        )
    }
    syncPromptYear?.let { year ->
        HolidaySyncPromptDialog(
            year = year,
            maxYear = holidayState.maxYear,
            onSyncNow = { viewModel.triggerHolidaySync() },
            onDismiss = { viewModel.dismissHolidaySyncPrompt() },
        )
    }
}
