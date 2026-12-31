package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.profile.presentation.AccountSettingsCard
import com.example.personalassistant.feature.profile.presentation.PendingAccountDeletion

/** 记账分组的长期设置（v3 属性行；账户与月截止日点开弹层编辑）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceSection(
    accounts: List<UserProfileEntity>,
    currentAccountId: Long,
    pendingDelete: PendingAccountDeletion?,
    onSwitch: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDeleteRequest: (UserProfileEntity) -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onAvatarClick: (UserProfileEntity) -> Unit,
    onAvatarRemove: (Long) -> Unit,
    onSetInitialBalance: (Long, Double) -> Unit,
    cutoffPolicy: MonthCutoffPolicy,
    cutoffDayText: String,
    onCutoffDayTextChange: (String) -> Unit,
    fallbackDayText: String,
    onFallbackDayTextChange: (String) -> Unit,
    requiresFallbackDay: Boolean,
    draftFallbackDay: Int?,
    currentCycleYm: String,
    draftCutoffDay: Int?,
    onSaveCutoff: () -> Unit,
    onOpenCategory: () -> Unit,
    onOpenBudget: () -> Unit,
    onOpenRecurringExpenses: () -> Unit = {},
    categoryBudgetEnabled: Boolean,
    onCategoryBudgetEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAccountsSheet by remember { mutableStateOf(false) }
    var showCutoffDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        ModuleHeader(icon = Icons.Rounded.AccountBalanceWallet, title = "记账")
        GroupEntryRow(
            title = "记账账户",
            value = "${accounts.size} 个",
            icon = {
                Icon(
                    imageVector = Icons.Rounded.AccountBalanceWallet,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { showAccountsSheet = true },
        )
        GroupEntryRow(
            title = "月截止日",
            value = "${cutoffPolicy.cutoffDay} 号",
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = { showCutoffDialog = true },
        )
        SettingSwitchRow(
            icon = Icons.Rounded.ShowChart,
            title = "按分类预算",
            checked = categoryBudgetEnabled,
            onCheckedChange = onCategoryBudgetEnabledChange,
        )
        GroupEntryRow(
            title = "分类管理",
            icon = {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onOpenCategory,
        )
        GroupEntryRow(
            title = "预算设置",
            icon = {
                Icon(
                    imageVector = Icons.Rounded.TrackChanges,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onOpenBudget,
        )
        GroupEntryRow(
            title = "固定支出管理",
            value = "管理每月固定支出",
            valueMuted = true,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Repeat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            },
            onClick = onOpenRecurringExpenses,
        )
    }

    if (showAccountsSheet) {
        ModalBottomSheet(onDismissRequest = { showAccountsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
            ) {
                AccountSettingsCard(
                    accounts = accounts,
                    currentAccountId = currentAccountId,
                    pendingDelete = pendingDelete,
                    onSwitch = onSwitch,
                    onCreate = onCreate,
                    onRename = onRename,
                    onDeleteRequest = onDeleteRequest,
                    onConfirmDelete = onConfirmDelete,
                    onDismissDelete = onDismissDelete,
                    onAvatarClick = onAvatarClick,
                    onAvatarRemove = onAvatarRemove,
                    onSetInitialBalance = onSetInitialBalance,
                )
            }
        }
    }

    if (showCutoffDialog) {
        AlertDialog(
            onDismissRequest = { showCutoffDialog = false },
            title = { Text("月截止日") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "设为 1 就是自然月；设为 15 则每月 15 号到下月 14 号算一个账期。所有账户共用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    OutlinedTextField(
                        value = cutoffDayText,
                        onValueChange = onCutoffDayTextChange,
                        label = { Text("截止日（${BillingCycle.MIN_CUTOFF_DAY}-${BillingCycle.MAX_CUTOFF_DAY}）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                    if (requiresFallbackDay) {
                        OutlinedTextField(
                            value = fallbackDayText,
                            onValueChange = onFallbackDayTextChange,
                            label = { Text("日期不足时的替代日（1-28）") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        )
                    }
                    Text(
                        text = "当前账期：${BillingCycle.displayRange(currentCycleYm, cutoffPolicy)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    if (draftCutoffDay != null) {
                        Text(
                            text = "保存后：${BillingCycle.displayRange(
                                currentCycleYm,
                                MonthCutoffPolicy(
                                    cutoffDay = draftCutoffDay,
                                    fallbackDay = draftFallbackDay ?: cutoffPolicy.fallbackDay,
                                    effectiveFromYm = currentCycleYm,
                                ),
                            )}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCutoff()
                        showCutoffDialog = false
                    },
                    enabled = draftCutoffDay != null && (!requiresFallbackDay || draftFallbackDay != null),
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showCutoffDialog = false }) { Text("取消") }
            },
        )
    }
}
