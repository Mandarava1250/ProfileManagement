package com.example.personalassistant.feature.finance.presentation.recurring

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.R
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.core.utils.AmountParser
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import com.example.personalassistant.feature.finance.presentation.util.MoneyFormat

/**
 * Phase 30 记账改造：固定支出管理弹窗
 *
 * 三块内容：
 * ① 已登记的固定支出（可启停 / 编辑 / 删除）
 * ② 「下次自动生成」预览 —— 用户最想知道的是「下个月会自动记哪几笔」
 * ③ 新增 / 编辑表单
 *
 * 入口在记账页顶栏的「更多」菜单里（`navigation/` 是本轮禁区，不能加新路由）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringExpenseSheet(
    onDismiss: () -> Unit,
    viewModel: RecurringExpenseViewModel = hiltViewModel(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<RecurringExpense?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.finance_recurring_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(
                    onClick = {
                        editing = null
                        showEditor = true
                    },
                ) {
                    Text(stringResource(R.string.finance_recurring_add))
                }
            }

            if (expenses.isEmpty()) {
                Text(
                    text = stringResource(R.string.finance_recurring_empty),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                expenses.forEach { expense ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = expense.name,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(
                                    R.string.finance_recurring_day,
                                    expense.dayOfMonth,
                                ) + " · " + MoneyFormat.format(centsToYuan(expense.amount)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(
                            checked = expense.enabled,
                            onCheckedChange = { viewModel.setEnabled(expense.id, it) },
                        )
                        TextButton(onClick = { viewModel.delete(expense.id) }) {
                            Text(stringResource(R.string.finance_recurring_delete))
                        }
                        TextButton(
                            onClick = {
                                editing = expense
                                showEditor = true
                            },
                        ) {
                            Text(stringResource(R.string.finance_recurring_edit))
                        }
                    }
                }
            }

            if (previews.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.finance_recurring_preview_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                previews.forEach { preview ->
                    Text(
                        text = stringResource(
                            R.string.finance_recurring_preview_item,
                            preview.expense.name,
                            MoneyFormat.format(centsToYuan(preview.expense.amount)),
                            "${preview.dueDate.monthValue}月${preview.dueDate.dayOfMonth}日",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            message?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showEditor) {
        RecurringExpenseEditorDialog(
            initial = editing,
            categories = categories,
            onDismiss = { showEditor = false },
            onConfirm = { expense ->
                viewModel.save(expense)
                editing = null
                showEditor = false
            },
        )
    }
}

/**
 * 新增 / 编辑固定支出表单
 *
 * 校验放在 UseCase 层（金额必须为正、几号必须合法），这里只做输入解析 ——
 * 解析失败时传 0 / 默认值，由 UseCase 抛出可读的错误信息。
 */
@Composable
private fun RecurringExpenseEditorDialog(
    initial: RecurringExpense?,
    categories: List<FinanceCategory>,
    onDismiss: () -> Unit,
    onConfirm: (RecurringExpense) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var amount by remember {
        mutableStateOf(initial?.amount?.let { MoneyFormat.formatPlain(centsToYuan(it)) } ?: "")
    }
    var day by remember { mutableStateOf(initial?.dayOfMonth?.toString() ?: "1") }
    var categoryId by remember { mutableStateOf(initial?.categoryId ?: 0L) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.finance_recurring_editor_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.finance_recurring_name_hint)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text(stringResource(R.string.finance_recurring_amount_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = day,
                    onValueChange = { input -> day = input.filter { it.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.finance_recurring_day_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Text(
                    text = stringResource(R.string.finance_recurring_category_label),
                    style = MaterialTheme.typography.labelMedium,
                )
                Column(
                    modifier = Modifier
                        .heightIn(max = 160.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    categories.forEach { category ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { categoryId = category.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = categoryId == category.id,
                                onClick = { categoryId = category.id },
                            )
                            Text(category.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val base = initial ?: RecurringExpense(
                        categoryId = categoryId,
                        name = name,
                        // 金额单位是整数「分」（Phase 31 3.3）→ 占位金额写 0 分，不是 0.0 元
                        amount = 0L,
                        dayOfMonth = 1,
                    )
                    onConfirm(
                        base.copy(
                            name = name,
                            // 旧实现是 `amount.toDoubleOrNull() ?: 0.0` ——
                            // 用户输入 "abc"，固定支出的金额悄悄变成 0，
                            // 之后每个月都会自动生成一条 0 元支出，而没有人会发现。
                            // 现在：解析不出来就**保留原值**（编辑时是旧金额），
                            // 同时 [AmountParser] 挡掉 NaN / Infinity / 超上限。
                            amount = yuanToCents(AmountParser.parse(amount) ?: centsToYuan(base.amount)),
                            dayOfMonth = day.toIntOrNull() ?: 1,
                            categoryId = categoryId,
                        ),
                    )
                },
            ) {
                Text(stringResource(R.string.finance_recurring_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.finance_recurring_cancel))
            }
        },
    )
}
