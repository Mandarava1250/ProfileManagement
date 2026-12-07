package com.example.personalassistant.feature.finance.presentation.category

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.personalassistant.R
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.presentation.util.IconRegistry
import com.example.personalassistant.core.ui.theme.onColorFor
import kotlin.math.roundToInt

/**
 * C 重构阶段 7：分类行
 *
 * - 左侧色块可点 → [onChangeColor]（弹 ColorPickerSheet）
 * - 中间文本可点 → [onRename]（弹 RenameCategoryDialog）
 * - 右侧 Edit 按钮 → [onEditIcon]（弹 IconPickerSheet）
 * - 右侧「合并」按钮 → [onMerge]（Phase 30 记账改造；**仅非默认分类**有）
 * - 非默认分类才显示「删除」按钮 → [onDelete]
 * - 最左侧**拖拽手柄** → 长按拖动排序（Phase 30 记账改造）
 *
 * ## Phase 30：为什么拖拽手势挂在**独立手柄**上，而不是整行
 *
 * 这一行上同时有 4 个可点元素（色块 / 文本 / 换图标 / 合并 / 删除）。
 * 若把 `detectDragGesturesAfterLongPress` 挂到整行，长按会和这些
 * `clickable` 抢事件 —— 表现是「有时拖不动、有时点不动」，
 * 而且这种 bug 极难复现与定位。
 * 挂到独立手柄上，手势目标就**只有这一个**，冲突从根上不存在：
 * 手柄不是 `clickable`，长按它不会触发任何别的东西，
 * 而行内的点击/编辑/删除行为完全不受影响。
 *
 * 视觉上也更明确：手柄是「这里可以拖」的信号。
 */
@Composable
internal fun CategoryRow(
    category: FinanceCategory,
    onDelete: () -> Unit,
    onEditIcon: () -> Unit,
    onRename: () -> Unit,
    onChangeColor: () -> Unit,
    onMerge: () -> Unit = {},
    isDragging: Boolean = false,
    translationY: Dp = 0.dp,
    onDragStart: () -> Unit = {},
    onDrag: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 拖拽中的行浮起来（阴影），让用户知道「这一行被拎起来了」
            .shadow(if (isDragging) 6.dp else 0.dp)
            // 拖拽中的行跟随手指
            .offset { IntOffset(0, translationY.roundToPx()) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ===== 拖拽手柄（Phase 30）=====
            Icon(
                imageVector = Icons.Rounded.DragHandle,
                contentDescription = stringResource(R.string.finance_category_drag_handle),
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                modifier = Modifier
                    .size(24.dp)
                    .pointerInput(category.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() },
                            onDrag = { change, dragAmount ->
                                // 吃掉位移：否则 LazyColumn 会跟着一起滚，拖拽排序无从谈起
                                change.consume()
                                onDrag(dragAmount.y)
                            },
                        )
                    },
            )

            // 色块可点 → 改颜色
            Surface(
                shape = CircleShape,
                color = Color(category.color),
                modifier = Modifier.padding(2.dp),
                onClick = onChangeColor,
            ) {
                Icon(
                    imageVector = IconRegistry.resolve(category.iconName),
                    contentDescription = null,
                    tint = onColorFor(Color(category.color)),
                    modifier = Modifier.padding(8.dp),
                )
            }

            // 中间文字 + 副标题可点 → 改名
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onRename),
            ) {
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (category.type == TransactionType.EXPENSE) "支出分类" else "收入分类",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }

            // 改图标
            IconButton(onClick = onEditIcon) {
                Icon(Icons.Rounded.Edit, contentDescription = "更换图标")
            }

            // 合并到其它分类（Phase 30）
            // ⚠️ 内置分类**没有**这个按钮：合并会把源分类删掉，而内置分类不可删除
            // （规则与理由见 FinanceRepositoryImpl.mergeCategory 的 KDoc）。
            if (!category.isDefault) {
                IconButton(onClick = onMerge) {
                    Icon(
                        Icons.AutoMirrored.Rounded.CallMerge,
                        contentDescription = stringResource(R.string.finance_category_merge_action),
                    )
                }
            }

            // 非默认：删 / 默认：文字标识
            if (!category.isDefault) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "删除",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                Text(
                    text = "默认",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
        }
    }
}
