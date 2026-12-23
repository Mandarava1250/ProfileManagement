package com.example.personalassistant.feature.me.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.core.academic.GpaRuleInputGuard
import com.example.personalassistant.core.academic.GradeMapping
import com.example.personalassistant.core.ui.components.BigTitleHeader
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces

/**
 * GPA 规则编辑页
 *
 * 字段：scaleMax / scaleMin / gradingScale（百分制→绩点）
 * 保存：调 [MeViewModel.updateGpaRule]
 *
 * Phase 26：顶栏换成大标题区；换算表的行从冷调 surfaceVariant 换成暖白 paper。
 */
@Composable
fun GpaRuleEditScreen(
    onBack: () -> Unit,
    viewModel: MeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var draft by remember(state.gpaRule) { mutableStateOf(state.gpaRule) }
    var errorText by remember { mutableStateOf<String?>(null) }

    // 输入文本的**本地态**：让用户能自由编辑（含清空、含「4.」这类中间态），
    // 写回 draft **之前**才过滤 + 夹取（见 [GpaRuleInputGuard]）。
    //
    // ⚠️ 以前这里是 `value = draft.scaleMax.toString()` + 直接 copy：
    // 输入 0 会撞上 `require(scaleMax > 0.0)`，从 onValueChange 抛出去 = **崩 App**。
    var scaleMaxText by remember(draft.scaleMax) { mutableStateOf(draft.scaleMax.toString()) }
    var scaleMinText by remember(draft.scaleMin) { mutableStateOf(draft.scaleMin.toString()) }

    Scaffold(
        topBar = {
            BigTitleHeader(
                title = "GPA 规则",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            val issue = gpaRuleValidationMessage(draft)
                            if (issue != null) {
                                errorText = issue
                            } else {
                                try {
                                    viewModel.updateGpaRule(draft)
                                    errorText = null
                                    onBack()
                                } catch (e: IllegalArgumentException) {
                                    errorText = e.message ?: "规则非法"
                                }
                            }
                        },
                    ) { Text("保存") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "说明：换算表是降序的百分制分数段，每段映射一个绩点。低于最低段落的分数按 scaleMin 计算。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("常用模板", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GpaRule.COMMON_PRESETS.forEach { (name, preset) ->
                    OutlinedButton(
                        onClick = {
                            draft = preset
                            scaleMaxText = preset.scaleMax.toString()
                            scaleMinText = preset.scaleMin.toString()
                            errorText = null
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(name) }
                }
            }

            OutlinedTextField(
                value = scaleMaxText,
                onValueChange = { text ->
                    scaleMaxText = text
                    GpaRuleInputGuard.parseScaleMax(text)?.let { newMax ->
                        val ceiling = maxOf(newMax, 4.0)
                        if (draft.gradingScale.all { it.gradePoint <= ceiling }) {
                            runCatching { draft.copy(scaleMax = newMax) }.onSuccess { draft = it }
                        }
                    }
                },
                label = { Text("最高绩点（如 4.0 / 4.3 / 5.0）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = scaleMinText,
                onValueChange = { text ->
                    scaleMinText = text
                    // 上限跟着 scaleMax 走 —— `require(scaleMin in 0.0..scaleMax)` 挡的就是它
                    GpaRuleInputGuard.parseScaleMin(text, draft.scaleMax)
                        ?.let { draft = draft.copy(scaleMin = it) }
                },
                label = { Text("最低绩点（不及格线对应）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(4.dp))
            Text("百分制 → 绩点 转换表", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))

            // 按 minScore 升序展示（编辑时按降序逻辑）
            val sorted = draft.gradingScale.sortedBy { it.minScore }
            sorted.forEachIndexed { idx, mapping ->
                GradeMappingRow(
                    mapping = mapping,
                    scaleMax = draft.scaleMax,
                    onMinScoreChange = { v ->
                        val newList = draft.gradingScale.toMutableList()
                        newList[draft.gradingScale.indexOf(mapping)] = mapping.copy(minScore = v)
                        draft = draft.copy(gradingScale = newList)
                    },
                    onGradePointChange = { v ->
                        val newList = draft.gradingScale.toMutableList()
                        if (v <= draft.scaleMax) {
                            newList[draft.gradingScale.indexOf(mapping)] = mapping.copy(gradePoint = v)
                            runCatching { draft.copy(gradingScale = newList) }.onSuccess { draft = it }
                        }
                    },
                    onDelete = {
                        val newList = draft.gradingScale.toMutableList()
                        newList.remove(mapping)
                        draft = draft.copy(gradingScale = newList)
                    },
                )
            }

            OutlinedButton(
                onClick = {
                    val newMapping = GradeMapping(
                        // ⚠️ 必须夹到 0..100：最低段为 0 时再减 10 会变成 -10，
                        // 而 [GradeMapping] 的 require 会当场抛异常 → 崩 App。
                        minScore = ((draft.gradingScale.minOfOrNull { it.minScore } ?: 60) - 10)
                            .coerceIn(GpaRuleInputGuard.MIN_SCORE_RANGE),
                        gradePoint = draft.scaleMin,
                    )
                    draft = draft.copy(gradingScale = draft.gradingScale + newMapping)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("新增一段")
            }

            val liveIssue = gpaRuleValidationMessage(draft)
            Text("换算预览", style = MaterialTheme.typography.titleMedium)
            Text(
                listOf(95, 85, 75, 65).joinToString("    ") { score ->
                    "${score} 分 → ${draft.scoreToGradePoint(score)}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            Spacer(Modifier.height(8.dp))
            (errorText ?: liveIssue)?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun gpaRuleValidationMessage(rule: GpaRule): String? {
    val ordered = rule.gradingScale.sortedByDescending { it.minScore }
    return when {
        ordered.map { it.minScore }.distinct().size != ordered.size -> "分数段下限不能重复"
        ordered.zipWithNext().any { (higher, lower) -> higher.gradePoint < lower.gradePoint } ->
            "高分段对应的绩点不能低于低分段"
        else -> null
    }
}

@Composable
private fun GradeMappingRow(
    mapping: GradeMapping,
    scaleMax: Double,
    onMinScoreChange: (Int) -> Unit,
    onGradePointChange: (Double) -> Unit,
    onDelete: () -> Unit,
) {
    // 输入文本的**本地态**：用户能自由编辑（含清空），写回上层**之前**才过滤 + 夹取。
    //
    // ⚠️ 这里原来是把 `it.toIntOrNull()` 直接丢给 `mapping.copy(minScore = ...)`，
    // 而 [GradeMapping] 的 init 有 `require(minScore in 0..100)` ——
    // data class 的 copy() 会重跑 init，于是非法值从 onValueChange 回调里抛出去 =
    // **直接崩 App**（真机实录：输入 600 → IllegalArgumentException）。
    var minScoreText by remember(mapping.minScore) { mutableStateOf(mapping.minScore.toString()) }
    var gradePointText by remember(mapping.gradePoint) { mutableStateOf(mapping.gradePoint.toString()) }
    val gradePointInvalid = gradePointText.toDoubleOrNull()?.let { it > scaleMax || !it.isFinite() } == true

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = LocalAppSurfaces.current.paper,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = minScoreText,
            onValueChange = { text ->
                minScoreText = text
                GpaRuleInputGuard.parseMinScore(text)?.let(onMinScoreChange)
            },
            label = { Text("≥分数") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f).padding(end = 4.dp),
        )
        OutlinedTextField(
            value = gradePointText,
            onValueChange = { text ->
                gradePointText = text
                GpaRuleInputGuard.parseGradePoint(text, scaleMax)?.let(onGradePointChange)
            },
            label = { Text("绩点") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = gradePointInvalid,
            supportingText = if (gradePointInvalid) ({ Text("不能超过当前最高绩点") }) else null,
            modifier = Modifier.weight(1f).padding(end = 4.dp),
        )
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = "删除")
        }
    }
}
