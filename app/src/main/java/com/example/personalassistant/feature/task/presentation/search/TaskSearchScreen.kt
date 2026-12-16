package com.example.personalassistant.feature.task.presentation.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.AppCard
import com.example.personalassistant.core.ui.components.EmptyState
import com.example.personalassistant.core.ui.components.InlineSearchBar
import com.example.personalassistant.core.ui.components.ensureBarContrast
import com.example.personalassistant.core.ui.components.ColorBar
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.feature.globalsearch.presentation.components.HighlightedText
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.presentation.util.taskCategoryColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 34：「搜索全部任务」页。
 *
 * ## 为什么单独一页（而不是塞进全局搜索）
 *
 * 全局搜索横跨 9 类数据（任务 / 事件 / 流水 / 课程 / 习惯 / 清单 / 标签 / 两种分类），
 * 结果按类型分组渲染。需求是「搜索**所有的任务**并从最新到最久排序」——
 * 那是任务模块内的一件事，单独一页更直接：一条列表、一种排序、点进去就是任务详情。
 *
 * 全局搜索本身**不动** —— 它的入口保留在「我」页。
 *
 * ## 视觉
 *
 * 搜索框走 Phase 26 的**内联底线**样式（与记账页的搜索条同一套画法），
 * 不用 `OutlinedTextField` 的方框壳。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskSearchScreen(
    onBack: () -> Unit,
    onTaskClick: (Long) -> Unit,
    viewModel: TaskSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("搜索任务") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.Close, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            InlineSearchBar(
                keyword = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = "搜索所有任务",
            )

            when {
                !state.hasQuery -> TaskSearchEmptyState(hasNoResult = false)
                state.hasNoResults -> TaskSearchEmptyState(hasNoResult = true)
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = AppSpacing.xs),
                ) {
                    items(state.results, key = { it.id }) { task ->
                        TaskSearchResultRow(
                            task = task,
                            query = state.query,
                            onClick = { onTaskClick(task.id) },
                        )
                    }
                }
            }
        }
    }
}

/** 一条搜索结果 */
@Composable
private fun TaskSearchResultRow(
    task: Task,
    query: String,
    onClick: () -> Unit,
) {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.xxs)
            .clickable(onClick = onClick),
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentPadding = PaddingValues(AppSpacing.sm),
        // 列表里密排的卡片不要阴影，否则一屏几十个会显得脏
        elevated = false,
    ) {
        // 标题（关键字高亮）
        HighlightedText(
            text = task.title,
            query = query,
            maxLines = 2,
        )

        // meta 行：分类竖条 / 清单 / 截止 / 最近更新
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = AppSpacing.xxs),
        ) {
            task.category?.let { category ->
                taskCategoryColor(category)?.let { argb ->
                    ColorBar(
                        color = ensureBarContrast(androidx.compose.ui.graphics.Color(argb)),
                        modifier = Modifier.height(11.dp),
                    )
                    Spacer(Modifier.width(AppSpacing.xxs))
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(AppSpacing.xs))
                }
            }
            task.dueDate?.let { due ->
                Text(
                    text = dueDateLabel(due),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.width(AppSpacing.xs))
            }
            // ⚠️ 口径写进界面 —— 用户看到的是「最近更新」，不是「创建顺序」
            Text(
                text = "最近更新 ${updatedAtLabel(task.updatedAt)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 空态（未输入 / 没搜到） */
@Composable
private fun TaskSearchEmptyState(hasNoResult: Boolean) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        EmptyState(
            illustration = com.example.personalassistant.R.drawable.ic_empty_search,
            title = if (hasNoResult) "没找到匹配的任务" else "输入关键字开始搜索",
            description = if (hasNoResult) {
                "换个词试试，搜索会匹配标题、描述、分类、标签和清单名"
            } else {
                "搜索会匹配标题、描述、分类、标签和清单名，结果按最近更新排序"
            },
        )
    }
}

/** 截止时间文案（今天 / 明天 / 昨天 / 月日 / 年月日） */
private fun dueDateLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when (date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> if (date.year == today.year) {
            "${date.monthValue}/${date.dayOfMonth}"
        } else {
            "${date.year}/${date.monthValue}/${date.dayOfMonth}"
        }
    }
}

/** 「最近更新」的相对时间文案（刚刚 / N 分钟前 / N 小时前 / M/d） */
private fun updatedAtLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val diff = now - millis
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        else -> {
            val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
            val today = LocalDate.now(zone)
            if (date.year == today.year) {
                "${date.monthValue}/${date.dayOfMonth}"
            } else {
                "${date.year}/${date.monthValue}/${date.dayOfMonth}"
            }
        }
    }
}
