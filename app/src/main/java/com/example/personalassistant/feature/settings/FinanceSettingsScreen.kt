package com.example.personalassistant.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.navigation.NavHostController
import com.example.personalassistant.feature.settings.sections.FinanceSection
import com.example.personalassistant.feature.finance.presentation.recurring.RecurringExpenseSheet
import com.example.personalassistant.navigation.Screen
import kotlinx.coroutines.launch

@Composable
fun FinanceModuleSettingsScreen(
    navController: NavHostController,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    cutoffViewModel: MonthCutoffViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ModuleSettingsScaffold(
        title = "记账设置",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) {
        FinanceSettingsContent(
            navController = navController,
            snackbarHostState = snackbarHostState,
            viewModel = viewModel,
            cutoffViewModel = cutoffViewModel,
        )
    }
}

/** 聚合设置页和记账专用页共用的唯一实现，数据都来自同一组仓库。 */
@Composable
fun FinanceSettingsContent(
    navController: NavHostController,
    snackbarHostState: SnackbarHostState,
    viewModel: SettingsViewModel = hiltViewModel(),
    cutoffViewModel: MonthCutoffViewModel = hiltViewModel(),
    handleStatusMessage: Boolean = true,
) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val currentAccountId by viewModel.currentAccountId.collectAsStateWithLifecycle()
    val pendingDeletion by viewModel.pendingDeletion.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val categoryBudgetEnabled by viewModel.categoryBudgetEnabled.collectAsStateWithLifecycle()
    val cutoffPolicy by cutoffViewModel.cutoffPolicy.collectAsStateWithLifecycle()
    val cutoffDayText by cutoffViewModel.cutoffDayText.collectAsStateWithLifecycle()
    val fallbackDayText by cutoffViewModel.fallbackDayText.collectAsStateWithLifecycle()
    val cutoffMessage by cutoffViewModel.message.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var avatarTargetAccountId by remember { mutableStateOf<Long?>(null) }
    var showRecurringExpenses by remember { mutableStateOf(false) }

    if (handleStatusMessage) {
        LaunchedEffect(statusMessage) {
            statusMessage?.let {
                scope.launch { snackbarHostState.showSnackbar(it) }
                viewModel.dismissStatusMessage()
            }
        }
    }
    LaunchedEffect(cutoffMessage) {
        cutoffMessage?.let {
            scope.launch { snackbarHostState.showSnackbar(it) }
            cutoffViewModel.dismissMessage()
        }
    }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { picked ->
        val target = avatarTargetAccountId
        avatarTargetAccountId = null
        if (picked != null && target != null) {
            viewModel.onAvatarPicked(target, picked)
        }
    }

    FinanceSection(
        accounts = accounts,
        currentAccountId = currentAccountId,
        pendingDelete = pendingDeletion,
        onSwitch = viewModel::switchAccount,
        onCreate = viewModel::createAccount,
        onRename = viewModel::renameAccount,
        onDeleteRequest = viewModel::requestDeleteAccount,
        onConfirmDelete = viewModel::confirmDeleteAccount,
        onDismissDelete = viewModel::dismissDeleteAccount,
        onAvatarClick = { account ->
            avatarTargetAccountId = account.id
            avatarPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onAvatarRemove = viewModel::onAvatarRemoved,
        onSetInitialBalance = viewModel::setInitialBalance,
        cutoffPolicy = cutoffPolicy,
        cutoffDayText = cutoffDayText,
        onCutoffDayTextChange = cutoffViewModel::setCutoffDayText,
        fallbackDayText = fallbackDayText,
        onFallbackDayTextChange = cutoffViewModel::setFallbackDayText,
        requiresFallbackDay = cutoffViewModel.requiresFallbackDay(),
        draftFallbackDay = cutoffViewModel.draftFallbackDay(),
        currentCycleYm = cutoffViewModel.currentCycleYm,
        draftCutoffDay = cutoffViewModel.draftCutoffDay(),
        onSaveCutoff = cutoffViewModel::save,
        onOpenCategory = { navController.navigate(Screen.FinanceCategory.route) },
        onOpenBudget = { navController.navigate(Screen.FinanceBudget.route) },
        onOpenRecurringExpenses = { showRecurringExpenses = true },
        categoryBudgetEnabled = categoryBudgetEnabled,
        onCategoryBudgetEnabledChange = viewModel::setCategoryBudgetEnabled,
    )

    if (showRecurringExpenses) {
        RecurringExpenseSheet(onDismiss = { showRecurringExpenses = false })
    }
}
