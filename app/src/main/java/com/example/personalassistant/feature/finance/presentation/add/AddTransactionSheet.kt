package com.example.personalassistant.feature.finance.presentation.add

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.AppCard
import com.example.personalassistant.core.ui.components.AppDivider
import com.example.personalassistant.core.ui.theme.AppRadii
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.presentation.components.CategoryChipRow
import com.example.personalassistant.feature.finance.presentation.category.AddCategoryDialog
import com.example.personalassistant.feature.finance.presentation.util.FinanceDateUtils

/**
 * Phase 7a：新增/编辑流水 BottomSheet
 *
 * 用法：
 * ```
 * AddTransactionSheet(
 *     onDismiss = { showSheet = false },
 *     editing = transactionForEdit,   // null = 新增模式
 * )
 * ```
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionSheet(
    onDismiss: () -> Unit,
    editing: Transaction? = null,
    viewModel: AddTransactionViewModel = hiltViewModel(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val existingCategoryNames by viewModel.existingCategoryNames.collectAsStateWithLifecycle()
    var showDatePicker by remember { mutableStateOf(false) }
    var showAddCategory by remember { mutableStateOf(false) }

    LaunchedEffect(editing?.id) {
        if (editing != null) viewModel.loadForEdit(editing) else viewModel.reset()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        AddTransactionSheetContent(
            state = uiState,
            categories = categories,
            onTypeChange = viewModel::setType,
            onAmountChange = viewModel::setAmount,
            onNoteChange = viewModel::setNote,
            onOpenDatePicker = { showDatePicker = true },
            onCategorySelect = viewModel::setCategory,
            onAddCategory = { showAddCategory = true },
            onPickedAttachments = viewModel::onPickedAttachments,
            onRemoveAttachment = viewModel::onRemoveAttachment,
            onSave = { viewModel.save(onDismiss) },
            onDelete = { viewModel.deleteCurrent(onDismiss) },
            onClose = onDismiss,
        )
    }

    if (showAddCategory) {
        AddCategoryDialog(
            existingNames = existingCategoryNames,
            initialType = uiState.type,
            onDismiss = { showAddCategory = false },
            onConfirm = { name, type, iconName, color ->
                viewModel.addCategory(name, type, iconName, color)
                showAddCategory = false
            },
        )
    }

    // DatePickerDialog 与 ModalBottomSheet 平级渲染，避免两个 Dialog 窗口叠加。
    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = FinanceDateUtils.toDatePickerMillis(uiState.date),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { picked ->
                            viewModel.setDate(FinanceDateUtils.fromDatePickerMillis(picked))
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("取消")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

/**
 * 记一笔表单的无状态内容（state in / callback out）。
 *
 * 外层只在这里处理一次 IME 内边距；滚动内容用 `weight(1f)` 吃掉剩余高度，
 * 底部操作区固定在键盘上方，避免键盘把保存按钮顶出屏幕。
 */
@Composable
fun AddTransactionSheetContent(
    state: AddTransactionViewModel.UiState,
    categories: List<FinanceCategory>,
    onTypeChange: (TransactionType) -> Unit,
    onAmountChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onCategorySelect: (Long) -> Unit,
    onAddCategory: (() -> Unit)? = null,
    onPickedAttachments: (List<android.net.Uri>) -> Unit,
    onRemoveAttachment: (Int) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (state.isEditing) "编辑这笔" else "记一笔",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }

            TypeSegmentedRow(
                selectedType = state.type,
                onTypeChange = onTypeChange,
                enabled = !state.isSubmitting,
            )

            AmountField(
                value = state.amountText,
                onValueChange = onAmountChange,
                type = state.type,
                enabled = !state.isSubmitting,
            )

            AppCard(
                contentPadding = PaddingValues(
                    horizontal = AppSpacing.md,
                    vertical = AppSpacing.sm,
                ),
                shape = RoundedCornerShape(AppRadii.card),
            ) {
                DateRow(
                    dateMillis = state.date,
                    onClick = {
                        focusManager.clearFocus()
                        onOpenDatePicker()
                    },
                )
                AppDivider()
                OutlinedTextField(
                    value = state.note,
                    onValueChange = onNoteChange,
                    label = { Text("备注（可选）") },
                    minLines = 1,
                    maxLines = 3,
                    enabled = !state.isSubmitting,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AppSpacing.xs),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                SectionTitle("分类")
                if (categories.isEmpty()) {
                    Text(
                        text = "当前类型还没有分类，可点击下方「新建分类」自定义添加",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                CategoryChipRow(
                    categories = categories,
                    selectedId = state.categoryId,
                    onSelect = onCategorySelect,
                    onAddCategory = onAddCategory,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.categoryId == null && categories.isNotEmpty()) {
                    Text(
                        text = "请选择分类",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            AttachmentSection(
                uris = state.attachmentUris,
                onPicked = onPickedAttachments,
                onRemove = onRemoveAttachment,
            )

            // Phase 5：转账不可编辑（两行必须成对变动），给明确提示而不是让人白改；
            // 以及任何写失败的原文都要显示出来，否则只剩「点了没反应」。
            if (state.isEditingTransfer) {
                MessageBanner(
                    text = "转账不支持修改。要调整金额，请先删除这一笔（会同时清掉对方账户的那一半）再重新转。",
                )
            }
            state.error?.let { msg ->
                MessageBanner(text = msg)
            }
        }

        AppDivider()
        Spacer(Modifier.size(AppSpacing.sm))
        ActionFooter(
            state = state,
            onSave = onSave,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun TypeSegmentedRow(
    selectedType: TransactionType,
    onTypeChange: (TransactionType) -> Unit,
    enabled: Boolean,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = selectedType == TransactionType.EXPENSE,
            onClick = { onTypeChange(TransactionType.EXPENSE) },
            enabled = enabled,
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) {
            Text(
                text = "支出",
                color = if (selectedType == TransactionType.EXPENSE) {
                    LocalAppColors.current.expenseInk
                } else {
                    LocalContentColor.current
                },
            )
        }
        SegmentedButton(
            selected = selectedType == TransactionType.INCOME,
            onClick = { onTypeChange(TransactionType.INCOME) },
            enabled = enabled,
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) {
            Text(
                text = "收入",
                color = if (selectedType == TransactionType.INCOME) {
                    LocalAppColors.current.incomeInk
                } else {
                    LocalContentColor.current
                },
            )
        }
    }
}

@Composable
private fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    type: TransactionType,
    enabled: Boolean,
) {
    val colors = LocalAppColors.current
    val amountColor = if (type == TransactionType.INCOME) colors.incomeInk else colors.expenseInk
    val currencyColor = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Text(
            text = "¥",
            style = MaterialTheme.typography.headlineMedium,
            color = currencyColor,
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.headlineMedium.copy(color = amountColor),
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier
                .weight(1f),
        )
    }
}

@Composable
private fun DateRow(
    dateMillis: Long,
    onClick: () -> Unit,
) {
    val relative = FinanceDateUtils.formatRelativeDate(dateMillis)
    val absolute = FinanceDateUtils.formatDate(dateMillis)
    val display = if (relative == absolute) absolute else "$relative · $absolute"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(AppRadii.chip))
            .semantics {
                contentDescription = "日期 $display，点击修改"
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
        Text(
            text = "日期",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = display,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun MessageBanner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(AppRadii.chip),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(AppSpacing.sm),
        )
    }
}

@Composable
private fun ActionFooter(
    state: AddTransactionViewModel.UiState,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf(false) }
    LaunchedEffect(state.isSubmitting) {
        if (!state.isSubmitting) pendingDelete = false
    }
    val deleting = state.isSubmitting && pendingDelete
    val saving = state.isSubmitting && !pendingDelete

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.isEditing) {
            OutlinedButton(
                onClick = {
                    pendingDelete = true
                    onDelete()
                },
                enabled = !state.isSubmitting,
                modifier = Modifier.weight(0.8f),
                contentPadding = PaddingValues(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
            ) {
                if (deleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(Modifier.size(AppSpacing.xs))
                    Text("删除中…")
                } else {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Button(
            onClick = onSave,
            enabled = state.canSave && !state.isSubmitting,
            modifier = Modifier.weight(if (state.isEditing) 1.2f else 1f),
            contentPadding = PaddingValues(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
        ) {
            if (saving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current,
                )
                Spacer(Modifier.size(AppSpacing.xs))
                Text("保存中…")
            } else {
                Text("保存")
            }
        }
    }
}
