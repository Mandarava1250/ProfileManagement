package com.example.personalassistant.feature.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.ui.components.AppSwitchRow
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.habit.domain.repository.HabitDisplayRepository
import com.example.personalassistant.feature.settings.sections.ChecklistSection
import com.example.personalassistant.feature.settings.sections.MeSettingsSection
import com.example.personalassistant.feature.settings.sections.TaskContentSection
import com.example.personalassistant.feature.settings.sections.TaskSection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Composable
fun TaskModuleSettingsScreen(
    onBack: () -> Unit,
    onOpenTemplateSettings: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ModuleSettingsScaffold(
        title = "任务设置",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) {
        TaskSection(onOpenTemplateSettings = onOpenTemplateSettings)
        Spacer(Modifier.height(20.dp))
        TaskContentSection(snackbarHostState = snackbarHostState)
        Spacer(Modifier.height(20.dp))
        ChecklistSection()
    }
}

@Composable
fun MeModuleSettingsScreen(
    onBack: () -> Unit,
    onOpenGpaRule: () -> Unit,
    onOpenProfile: () -> Unit = {},
) {
    ModuleSettingsScaffold(title = "我的设置", onBack = onBack) {
        MeSettingsSection(onOpenGpaRule = onOpenGpaRule, onOpenProfile = onOpenProfile)
    }
}

@HiltViewModel
class HabitSettingsViewModel @Inject constructor(
    private val repository: HabitDisplayRepository,
) : ViewModel() {
    val showInCalendar: StateFlow<Boolean> = repository.observeShowInCalendar()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun setShowInCalendar(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { repository.setShowInCalendar(enabled) }
                .onFailure { _message.value = "保存习惯设置失败：${it.message ?: "请重试"}" }
        }
    }

    fun dismissMessage() {
        _message.value = null
    }
}

@Composable
fun HabitModuleSettingsScreen(
    onBack: () -> Unit,
    onOpenHabits: (() -> Unit)? = null,
    viewModel: HabitSettingsViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ModuleSettingsScaffold(
        title = "习惯设置",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) {
        HabitSettingsContent(
            snackbarHostState = snackbarHostState,
            onOpenHabits = onOpenHabits,
            viewModel = viewModel,
        )
    }
}

@Composable
fun HabitSettingsContent(
    snackbarHostState: SnackbarHostState,
    onOpenHabits: (() -> Unit)? = null,
    viewModel: HabitSettingsViewModel = hiltViewModel(),
) {
    val showInCalendar by viewModel.showInCalendar.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) {
        message?.let {
            scope.launch { snackbarHostState.showSnackbar(it) }
            viewModel.dismissMessage()
        }
    }
    AppSwitchRow(
        icon = Icons.Rounded.Sync,
        title = "在日历中显示习惯",
        checked = showInCalendar,
        onCheckedChange = viewModel::setShowInCalendar,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "该开关只控制习惯模块在日历中的显示，不会修改其他日历设置。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
    )
    if (onOpenHabits != null) {
        Spacer(Modifier.height(8.dp))
        GroupEntryRow(
            title = "管理习惯",
            value = "新建、编辑与删除习惯",
            valueMuted = true,
            onClick = onOpenHabits,
        )
    }
}
