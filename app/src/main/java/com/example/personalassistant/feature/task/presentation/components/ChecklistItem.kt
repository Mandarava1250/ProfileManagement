package com.example.personalassistant.feature.task.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.personalassistant.R
import com.example.personalassistant.core.ui.components.ColorBar
import com.example.personalassistant.core.ui.components.RingCheckbox
import com.example.personalassistant.core.ui.components.PriorityCheckbox
import com.example.personalassistant.core.ui.components.ensureBarContrast
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.util.taskCategoryColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import androidx.compose.ui.text.style.TextDecoration

/**
 * 清单项（独立清单 / 任务详情子清单 / 编辑页子清单 共用）
 *
 * ## Phase 15：展示增强 —— 全部走**可选参数**，默认关闭
 *
 * 老调用方（任务详情页的 `SubTaskSection`）只传前三个参数，行为与以前**完全一致**：
 * 分类 / 截止时间 / 优先级 / 金额 / 标签 / 编辑入口都不显示。
 * 独立清单页（`ChecklistTab`）才会把这些参数打开。
 *
 * @param item 清单项本体（Domain 模型）
 * @param onToggleComplete 勾选回调
 * @param onDelete 删除回调
 * @param category 分类名（null = 不显示分类色点）
 * @param dueDate 截止时间（毫秒时间戳，null = 不显示）
 * @param priority 优先级（null = 不显示优先级标识）
 * @param amount 金额（null = 不显示）
 * @param tags 标签（空列表 = 不显示标签 chip）
 * @param onEdit 编辑入口（null = 不显示编辑按钮）
 * @param onLongPress 长按回调（null = 不启用长按手势）
 * @param onTagClick 点标签 chip 的回调（null = 点了没反应）
 */
@Composable
fun ChecklistItem(
    item: Task,
    onToggleComplete: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    // ===== Phase 15 新增（全部可选，默认关闭 → 老调用方零影响）=====
    category: String? = null,
    dueDate: Long? = null,
    priority: TaskPriority? = null,
    amount: Double? = null,
    tags: List<Tag> = emptyList(),
    descriptionPreview: String? = null,
    attachmentCount: Int = 0,
    onEdit: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onTagClick: ((Long) -> Unit)? = null,
) {
    ChecklistItemRow(
        title = item.title,
        isCompleted = item.isCompleted,
        onToggleComplete = onToggleComplete,
        onDelete = onDelete,
        modifier = modifier,
        category = category,
        dueDate = dueDate,
        priority = priority,
        amount = amount,
        tags = tags,
        onEdit = onEdit,
        onLongPress = onLongPress,
        onTagClick = onTagClick,
    )
}

/**
 * 清单项的**公共行** —— 独立清单页的卡片与旧的 [ChecklistItem] 共用同一套画法。
 *
 * 结构：勾选框 + （标题 / 元信息）+ 尾部操作按钮。
 *
 * @param gestureKey 长按手势的 key（一般传清单项 id）—— 变了才重启手势检测，
 *                    避免每次重组都把长按打断
 * @param selectionMode Phase 18.6：多选模式（左侧勾选框变成「选中」框，尾部按钮隐藏）
 * @param selected 多选模式下该项是否被选中
 * @param onToggleSelect 多选模式下点勾选框的回调
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChecklistItemRow(
    title: String,
    isCompleted: Boolean,
    onToggleComplete: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    category: String? = null,
    dueDate: Long? = null,
    priority: TaskPriority? = null,
    amount: Double? = null,
    tags: List<Tag> = emptyList(),
    descriptionPreview: String? = null,
    attachmentCount: Int = 0,
    onEdit: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onTagClick: ((Long) -> Unit)? = null,
    gestureKey: Any? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    // ===== Phase 18.6：多选 =====
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: (() -> Unit)? = null,
) {
    // rememberUpdatedState：手势检测只在 gestureKey 变化时重启，
    // 但回调要永远拿到最新的一份，否则长按会调到旧数据。
    val currentLongPress by rememberUpdatedState(onLongPress)


    Column(modifier = modifier.fillMaxWidth()) {
        // 顶部对齐：圆环要跟**标题**齐平，而不是跟「标题 + meta」这一整块居中。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 圆环勾选框 —— 自带 28dp 布局槽（视觉圆环 + 右侧留白），不要再自己加 padding。
            // 多选模式下同一个圆环表达「已选中」，不再另画一个方框。
            PriorityCheckbox(
                checked = if (selectionMode) selected else isCompleted,
                priorityColor = if (priority != null) {
                    priorityInk(priority)
                } else {
                    MaterialTheme.colorScheme.outline
                },
                onCheckedChange = {
                    if (selectionMode) onToggleSelect?.invoke() else onToggleComplete(it)
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                // 标题行：标题 + 行尾折叠箭头（trailingContent）。
                // 折叠箭头以前是整条满宽的独立行，视觉上像另一条内容，
                // 现在收进标题行末尾，跟标题一起被省略号约束。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .combinedClickable(
                                enabled = !selectionMode && (onEdit != null || currentLongPress != null),
                                onClick = { onEdit?.invoke() },
                                onLongClick = currentLongPress?.let { { it() } },
                            ),
                    ) {
                        Text(
                            text = title,
                            style = AppRowTitle,
                            color = if (isCompleted) {
                                MaterialTheme.colorScheme.outline
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            // Phase 25：标题单行（滴答的风格）。两行标题会把行高撑开，
                            // 列表扫视时节奏很乱；多出来的信息下沉到下面的 meta 区（FlowRow 会自动换行）。
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            // 已完成态划一道删除线。
                            //
                            // 之前这里自己按 TextLayoutResult 的行度量画线，想让删除线
                            // 用分隔线色、比文字浅 —— 但当前 Compose 版本的 TextLayoutResult
                            // 上取不到行基线与行宽，编译不过。
                            // 改回 TextDecoration.LineThrough：删除线跟着文字色走，
                            // 跟日历页、任务详情页、清单编辑页的画法完全一致。
                            textDecoration = null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    trailingContent?.invoke()
                }
                if (descriptionPreview != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = AppSpacing.xxs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = descriptionPreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (isCompleted) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (attachmentCount > 0) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = "包含 $attachmentCount 个附件",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                ChecklistMetaRow(
                    category = category,
                    dueDate = dueDate,
                    priority = priority,
                    amount = amount,
                    tags = tags,
                    onTagClick = onTagClick,
                )
            }
            // 独立清单页：点标题进编辑 + 滑动删除，行尾不再挂编辑/删除大图标（滴答式）。
            // 详情页的子任务列表没有「点标题编辑」入口，保留删除按钮。
            if (!selectionMode && onEdit == null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * 清单项下方的元信息行：分类竖条 / 优先级 / 截止时间 / 金额 / 标签。
 *
 * Phase 26：**全是纯文字，没有底色胶囊**。
 * 之前每条信息都套一个 `surfaceVariant` 药丸，一行里挤着四个灰底小块，
 * 颜色种类多、视觉噪音大；这套方案里「色只做标识」，信息靠文字本身。
 *
 * 一个都没有时整行不渲染 —— 这样老的 [ChecklistItem] 不会多出空行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChecklistMetaRow(
    category: String?,
    dueDate: Long?,
    priority: TaskPriority?,
    amount: Double?,
    tags: List<Tag>,
    onTagClick: ((Long) -> Unit)?,
) {
    val hasMeta = category != null || dueDate != null || priority != null ||
        amount != null || tags.isNotEmpty()
    if (!hasMeta) return

    val appColors = LocalAppColors.current
    val muted = MaterialTheme.colorScheme.outline

    // meta 区跟标题左缘对齐：它跟标题在同一个 Column 里，
    // 所以这里**不能再加左缩进**（之前多缩进 4dp，色点跟标题不在一条竖线上）。
    Column(modifier = Modifier.padding(top = AppSpacing.xxs)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs),
        ) {
            if (category != null) {
                CategoryLabel(category = category)
            }
            if (dueDate != null) {
                val days = daysUntilDue(dueDate)
                val overdue = days < 0
                MetaIconItem(
                    icon = Icons.Rounded.CalendarMonth,
                    text = dueDateLabel(dueDate),
                    // 逾期是唯一需要「喊一下」的信息 —— 用支出语义色（固定色，不跟主题色走）
                    // 未来日期用品牌强调色展示「剩余 N 天」，与逾期形成区分。
                    color = when {
                        overdue -> appColors.expenseInk
                        days > 0 -> MaterialTheme.colorScheme.primary
                        else -> muted
                    },
                    fontWeight = if (overdue || days > 0) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
            if (amount != null) {
                MetaText(
                    text = stringResource(R.string.checklist_amount, formatAmountNumber(amount)),
                    color = muted,
                )
            }
        }
        if (tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs),
                modifier = Modifier.padding(top = AppSpacing.xxs),
            ) {
                tags.forEach { tag ->
                    TagChip(
                        tag = tag,
                        selected = false,
                        onClick = { onTagClick?.invoke(tag.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaIconItem(
    icon: ImageVector,
    text: String,
    color: Color,
    fontWeight: FontWeight = FontWeight.Normal,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = fontWeight,
            maxLines = 1,
        )
    }
}

/** meta 区里的一小段纯文字（无底色）。 */
@Composable
private fun MetaText(
    text: String,
    color: Color,
    fontWeight: FontWeight = FontWeight.Normal,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        fontWeight = fontWeight,
        maxLines = 1,
    )
}

/**
 * 分类竖条 + 分类名（色值取自 [LocalTaskCategories] —— Phase 34 起含自定义分类）。
 *
 * Phase 26：10dp 圆点改成 3dp 竖条 —— 色只做标识，不再占一块圆饼。
 * 竖条是「非文字的 UI 元素」，浅色分类在白底上对比度不够，
 * 所以走 [ensureBarContrast] 压暗到 ≥ 3:1 再画。
 */
@Composable
private fun CategoryLabel(category: String) {
    MetaIconItem(
        icon = Icons.Rounded.Folder,
        text = category,
        color = MaterialTheme.colorScheme.outline,
    )
}

/**
 * 分类色：按分类名查 [LocalTaskCategories]，查不到用中性描边色。
 *
 * Phase 34：`colorHex` 现在是 **ARGB Long**（与 [Tag.colorHex] / [TaskList.colorHex] 同款），
 * Compose 的 [Color] 有 Long 重载，直接喂即可 —— 不用再自己解析文本了。
 * 查不到（分类被删了 / 老数据没登记）→ 中性色，不让整页崩。
 */
@Composable
internal fun categoryBarColor(category: String): Color {
    val argb = taskCategoryColor(category)
    return argb?.let { Color(it) } ?: MaterialTheme.colorScheme.outline
}

/** 优先级语义色（与任务卡 `TaskItem` 同一套 token）。 */
@Composable
internal fun priorityInk(priority: TaskPriority): Color {
    return taskPriorityInk(
        priority = priority,
        colors = LocalAppColors.current,
        neutral = MaterialTheme.colorScheme.outline,
    )
}

/** 截止时间的可读文案（今天 / 明天 / 昨天 / 月日 / 年月日）。 */
@Composable
internal fun dueDateLabel(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    val days = ChronoUnit.DAYS.between(today, date)
    return when {
        days == 0L -> stringResource(R.string.checklist_due_today)
        days == 1L -> stringResource(R.string.checklist_due_tomorrow)
        days == -1L -> stringResource(R.string.checklist_due_yesterday)
        days > 1L -> "剩余${days}天"
        days < -1L -> "已逾期${-days}天"
        else -> if (date.year == today.year) {
            "${date.monthValue}/${date.dayOfMonth}"
        } else {
            "${date.year}/${date.monthValue}/${date.dayOfMonth}"
        }
    }
}

/** 距离截止日期的天数：正数 = 未来，0 = 今天，负数 = 已逾期。 */
internal fun daysUntilDue(millis: Long): Long {
    val zone = ZoneId.systemDefault()
    val due = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    return ChronoUnit.DAYS.between(LocalDate.now(zone), due)
}

/** 是否已逾期（按「天」判定：截止日期早于今天就算逾期）。 */
internal fun isOverdue(millis: Long): Boolean {
    val zone = ZoneId.systemDefault()
    val due = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    return due.isBefore(LocalDate.now(zone))
}

/** 金额格式化：固定两位小数，不受系统 Locale 影响（避免小数点变成逗号）。 */
internal fun formatAmountNumber(amount: Double): String {
    val scaled = Math.round(amount * 100.0)
    val sign = if (scaled < 0) "-" else ""
    val abs = Math.abs(scaled).toLong()
    return "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
}
