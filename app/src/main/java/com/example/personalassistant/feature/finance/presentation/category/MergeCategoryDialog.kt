package com.example.personalassistant.feature.finance.presentation.category

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.personalassistant.R
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory

/**
 * Phase 30 记账改造：分类合并对话框。
 *
 * 让用户选「目标分类」，并可选是否把目标分类改名成源的名字。
 *
 * ## 候选目标只列同类型的分类
 *
 * 跨类型合并（支出 → 收入）会被 Repository 拒绝（`TYPE_MISMATCH`），
 * 与其让用户选完再被拒，不如**根本不列**。同账户由数据层保证
 * （分类管理页看到的就是当前账户的分类）。
 *
 * @param source 源分类（要被合并掉的那个）
 * @param candidates 候选目标分类（已按「同类型、排除自己」过滤）
 */
@Composable
internal fun MergeCategoryDialog(
    source: FinanceCategory,
    candidates: List<FinanceCategory>,
    onDismiss: () -> Unit,
    onConfirm: (target: FinanceCategory, renameTargetToSource: Boolean) -> Unit,
) {
    var selectedId by remember { mutableStateOf<Long?>(null) }
    // 默认**保持目标名**（改名是可选动作，不是默认动作）
    var renameTargetToSource by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.finance_category_merge_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.finance_category_merge_desc, source.name),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (candidates.isEmpty()) {
                    Text(
                        text = stringResource(R.string.finance_category_merge_no_target),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.finance_category_merge_target_label),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    Column(
                        modifier = Modifier
                            .heightIn(max = 200.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        candidates.forEach { candidate ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedId = candidate.id },
                            ) {
                                RadioButton(
                                    selected = selectedId == candidate.id,
                                    onClick = { selectedId = candidate.id },
                                )
                                Text(text = candidate.name)
                            }
                        }
                    }
                    // ===== 可选：同时把目标改名成源的名字 =====
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { renameTargetToSource = !renameTargetToSource }
                            .padding(top = 8.dp),
                    ) {
                        Checkbox(
                            checked = renameTargetToSource,
                            onCheckedChange = { renameTargetToSource = it },
                        )
                        Text(
                            text = stringResource(
                                R.string.finance_category_merge_rename_option,
                                source.name,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            val selected = candidates.firstOrNull { it.id == selectedId }
            TextButton(
                onClick = { selected?.let { onConfirm(it, renameTargetToSource) } },
                enabled = selected != null,
            ) { Text(stringResource(R.string.finance_category_merge_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.finance_category_merge_cancel))
            }
        },
    )
}
