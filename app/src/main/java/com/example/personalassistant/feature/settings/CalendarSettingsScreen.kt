package com.example.personalassistant.feature.settings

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
