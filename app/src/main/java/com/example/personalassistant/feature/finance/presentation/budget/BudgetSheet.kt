package com.example.personalassistant.feature.finance.presentation.budget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.model.TodayRemainingMode
import com.example.personalassistant.feature.finance.presentation.components.BudgetRatioBar
import com.example.personalassistant.feature.finance.presentation.util.MoneyFormat

/**
 * C 重构阶段 3：月度预算 Sheet
 *
 * - B 修复：原 [LaunchedEffect(persisted)] 每次 persisted 流发值都会覆盖 _editing，
 *   用户正在改的草稿会被吞掉；现在只在**首次**拉到值时加载一次。
 * - C：预算编辑字段下方插入 [MonthPickerBar]，点击中部文本会浮 [YearMonthPickerSheet]。
 * - Phase 13：内容抽到 [BudgetForm]，让预算既能以底部弹窗出现（记账页），
 *   也能以独立页面出现（设置页的「记账」分组入口）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetSheet(
    onDismiss: () -> Unit,
    viewModel: BudgetViewModel = hiltViewModel(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        BudgetForm(
            viewModel = viewModel,
            onSaveDone = onDismiss,
        )
    }
}

/**
 * 预算表单内容（不含外层容器）。
 *
 * [BudgetSheet]（底部弹窗）与 [BudgetScreen]（独立页面）共用这一份，
 * 保证两处看到的字段、校验、保存行为完全一致。
 */
@Composable
fun BudgetForm(
    modifier: Modifier = Modifier,
    viewModel: BudgetViewModel = hiltViewModel(),
    /** 标题；独立页面有自己的 TopAppBar 时传 null */
    title: String? = "月度预算",
    /** 保存成功后回调（弹窗用来关闭自己；独立页面用来 popBackStack） */
    onSaveDone: () -> Unit = {},
) {
    val editing by viewModel.editing.collectAsStateWithLifecycle()
    val persisted by viewModel.persistedBudget.collectAsStateWithLifecycle()
    // C：当前选中的月份（来自 VM）
    val yearMonth by viewModel.yearMonth.collectAsStateWithLifecycle()
    // 月截止日策略（全局设置）—— 只读，写入在设置页
    val cutoffPolicy by viewModel.cutoffPolicy.collectAsStateWithLifecycle()
    // C：是否显示年份选择 Sheet
    var showYearMonthPicker by remember { mutableStateOf(false) }
    // 批次 C：「今日剩余」显示口径
    val todayRemainingMode by viewModel.todayRemainingMode.collectAsStateWithLifecycle()
    // Phase 30 记账改造：分类预算总开关（默认关）
    val categoryBudgetEnabled by viewModel.categoryBudgetEnabled.collectAsStateWithLifecycle()
    // Phase 30 记账改造：分类预算行（开关关时是空列表 → UI 整块不渲染）
    val categoryBudgetRows by viewModel.categoryBudgetRows.collectAsStateWithLifecycle()
    // Phase 32 G4：分类额度合计超过月度总额度时的提醒（null = 没超）
    val categoryBudgetWarning by viewModel.categoryBudgetWarning.collectAsStateWithLifecycle()

    // B 修复：只在**首次**有 persisted 时加载；后续 persisted 流更新不再覆盖 _editing
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(persisted) {
        if (!loaded && persisted != null) {
            viewModel.loadFromPersisted(persisted)
            loaded = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
            )
        }

        // C：月份选择器
        MonthPickerBar(
            yearMonth = yearMonth,
            onPrev = { viewModel.goPrevMonth() },
            onNext = { viewModel.goNextMonth() },
            onTapYearMonth = { showYearMonthPicker = true },
            subtitle = BillingCycle.displayRange(yearMonth, cutoffPolicy),
        )

        OutlinedTextField(
            value = editing.totalAmountText,
            onValueChange = viewModel::setAmount,
            label = { Text("本月可用金额") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = editing.warningThresholdText,
            onValueChange = viewModel::setWarningThreshold,
            label = { Text("警告阈值（剩余低于此值时变橙）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        // ===== 批次 C：「今日剩余」显示口径 =====
        //
        // 放在预算弹窗而不是记账页顶栏：这是一条**显示偏好**，
        // 和「每天自动刷新零钱池」「昨日剩余结转今天」是同一类东西，放一起好找。
        Text(
            text = "「今日剩余」显示方式",
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TodayRemainingMode.entries.forEach { mode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.clickable { viewModel.setTodayRemainingMode(mode) },
                ) {
                    RadioButton(
                        selected = todayRemainingMode == mode,
                        onClick = { viewModel.setTodayRemainingMode(mode) },
                    )
                    Text(
                        text = when (mode) {
                            TodayRemainingMode.FIXED -> "固定（本月还能花多少）"
                            TodayRemainingMode.AUTO -> "自动（按剩余天数均摊）"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        // ===== 月截止日（全局设置，所有月份共用）=====
        //
        // Phase 13：截止日输入框搬到「设置 → 记账 → 月截止日」了。
        // 这里只保留一句指路 —— 账期区间本身由 MonthPickerBar 的副标题展示。
        Text(
            text = "账期区间由「设置 → 记账 → 月截止日」决定",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("每天自动刷新零钱池", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = editing.isAutoRefresh,
                onCheckedChange = viewModel::setAutoRefresh,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("昨日剩余结转今天", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = editing.carryOverEnabled,
                onCheckedChange = viewModel::setCarryOverEnabled,
            )
        }

        // ===== Phase 30 记账改造：分类预算总开关 =====
        //
        // 放在预算表单里而不是「设置」页：它跟「本月可用金额」是同一件事的两个口径
        // （总额度 vs 分类额度），放一起用户才想得到「我也能按分类设」。
        //
        // ⚠️ 默认**关** —— 关着时下面整块分类预算 UI 不渲染，
        // 且总额度的行为与本功能上线前逐字一致。
        Text(
            text = stringResource(R.string.finance_category_budget_enable),
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.finance_category_budget_enable_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = categoryBudgetEnabled,
                onCheckedChange = viewModel::setCategoryBudgetEnabled,
            )
        }

        // 开关打开后才渲染分类预算区 —— 关着时这段 UI **完全不存在**
        if (categoryBudgetEnabled) {
            Text(
                text = stringResource(R.string.finance_category_budget_section),
                style = MaterialTheme.typography.titleSmall,
            )
            // Phase 32 G4：分类额度合计超过月度总额度 —— 只提醒不拦截（用户可能就是想看哪个分类超了）
            categoryBudgetWarning?.let { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalAppColors.current.expenseInk,
                )
            }

            // Phase 32 G6：沿用上月额度——显式按钮，不点就不动（用户可能想每月重新规划）。
            TextButton(onClick = { viewModel.copyPrevMonthCategoryBudgets() }) {
                Text(
                    text = "沿用上个月的分类额度",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            categoryBudgetRows.forEach { row ->
                CategoryBudgetRowItem(
                    row = row,
                    onAmountChange = { viewModel.setCategoryBudgetAmount(row.categoryId, it) },
                )
            }
        }

        Button(
            onClick = { viewModel.save(onSaveDone) },
            enabled = editing.canSave,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("保存预算") }
    }

    // C：弹层选历史月份
    if (showYearMonthPicker) {
        YearMonthPickerSheet(
            currentYearMonth = yearMonth,
            availableMonths = viewModel.allBudgetYearMonths.collectAsStateWithLifecycle().value,
            onPick = { picked ->
                viewModel.setYearMonth(picked)
                showYearMonthPicker = false
            },
            onDismiss = { showYearMonthPicker = false },
        )
    }
}

/**
 * 分类预算的一行（Phase 30 记账改造）
 *
 * 左边分类名 + 右边额度输入框，下面一行「已花 / 预算」。
 *
 * 为什么不用带 label 的 [OutlinedTextField]：一行一个 label 会把整个列表撑得很高，
 * 而分类名已经在左边了 —— 输入框只需要一个轻量的占位提示（「预算额」）。
 */
@Composable
private fun CategoryBudgetRowItem(
    row: BudgetViewModel.CategoryBudgetRow,
    onAmountChange: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = row.categoryName,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = row.amountText,
                onValueChange = onAmountChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.finance_category_budget_amount_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(120.dp),
            )
        }
        // 「已花」只统计支出（收入与转账都不算）—— 口径由数据层锁死
        Text(
            text = stringResource(
                R.string.finance_category_budget_spent,
                MoneyFormat.formatPlain(row.spentAmount),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (row.isOverBudget) {
                LocalAppColors.current.expenseInk
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )

        // Phase 32 G4：超支预警 —— 只写「已花」用户得自己算，明说超了多少才是有用的信息。
        if (row.isOverBudget && row.budgetAmount != null) {
            Text(
                text = "已超支 ${MoneyFormat.formatPlain(row.budgetAmount - row.spentAmount)}",
                style = MaterialTheme.typography.bodySmall,
                color = LocalAppColors.current.expenseInk,
            )
        }

        // Phase 32 G4：分类行的额度比例条。
        // 没设额度（ratio == null）时整条不渲染 —— 不显示空壳。
        BudgetRatioBar(
            ratio = row.ratio?.toFloat(),
            isOverBudget = row.isOverBudget,
        )
    }
}
