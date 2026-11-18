package com.example.personalassistant.feature.timetable.presentation.edit.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.personalassistant.feature.timetable.domain.model.Period
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 「节数」选择器 —— **滚轮式**
 *
 * ## 结构
 *
 * ```
 *  （周几）  /  第 X 节  -  第 Y 节
 *    滚轮        滚轮       滚轮
 * ```
 *
 * 三根竖向滚轮，各自独立上下滑动，松手自动吸附到整格。
 *
 * ## 为什么从网格改成滚轮
 *
 * 之前那一版是「7 行（周几）× N 列（节次）」的网格：
 *
 * - 手机上 AlertDialog 只有 ~280dp 宽，一行放不下 12 节 → 只能横向滚，
 *   而横向滚的时候**看不到自己在第几列**（没有固定表头），很容易滑过头；
 * - 一个「上课时间」本来就只属于一天，网格里那 6 行永远用不上的「周几」
 *   反而把「节次」挤出了屏幕；
 * - 想选「第 3 讲 - 第 5 节」要点两次，第二次还可能点到区间内部导致没反应。
 *
 * 滚轮把三个维度拆开：周几一根、起止节各一根，谁也不挤谁。
 *
 * ## 联动规则
 *
 * - 结束节**永远不早于**开始节：把开始节往上推，结束节跟着推；反过来也一样。
 *   不会出现「第 5 节 - 第 1 节」这种反着的区间。
 * - 点滚轮里的某一项 = 直接选中它（不用滑）。
 *
 * @param periods 当前课时表（决定「第 N 节」有哪些、每节多长）
 * @param initialDayOfWeek 初始选中的星期（1=周一）
 * @param initialStartIndex 初始开始节（= [Period].index）
 * @param initialEndIndex 初始结束节
 * @param onDismiss 取消
 * @param onConfirm 确定：回传 (星期, 开始节 index, 结束节 index)
 */
@Composable
fun WeekPeriodPickerDialog(
    periods: List<Period>,
    initialDayOfWeek: Int = 1,
    initialStartIndex: Int = 1,
    initialEndIndex: Int = 1,
    onDismiss: () -> Unit,
    onConfirm: (dayOfWeek: Int, startIndex: Int, endIndex: Int) -> Unit,
) {
    if (periods.isEmpty()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("节数") },
            text = {
                Text(
                    text = "还没有课时表，请先到课表设置里配置。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("知道了") }
            },
        )
        return
    }

    val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val periodLabels = periods.map { "第${it.index}节" }

    // 滚轮按**位置**索引，回传时再翻回 period.index ——
    // 万一用户自定义的节次不连续（1,2,5），位置和 index 也不会错位。
    fun posOf(index: Int): Int = periods.indexOfFirst { it.index == index }.coerceAtLeast(0)

    var dayPos by rememberSaveable { mutableStateOf((initialDayOfWeek - 1).coerceIn(0, 6)) }
    var startPos by rememberSaveable { mutableStateOf(posOf(initialStartIndex)) }
    var endPos by rememberSaveable {
        mutableStateOf(posOf(initialEndIndex).coerceAtLeast(posOf(initialStartIndex)))
    }

    // 结束节不能早于开始节：谁动了，另一个跟着让位
    fun setStart(newPos: Int) {
        startPos = newPos
        if (endPos < newPos) endPos = newPos
    }

    fun setEnd(newPos: Int) {
        endPos = newPos
        if (startPos > newPos) startPos = newPos
    }

    val startIndex = periods[startPos].index
    val endIndex = periods[endPos].index

    val summary = buildString {
        append(dayLabels[dayPos])
        append(' ')
        if (startIndex == endIndex) {
            append("第")
            append(startIndex)
            append("节")
        } else {
            append("第")
            append(startIndex)
            append("节 - 第")
            append(endIndex)
            append("节")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("节数") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // 周几
                    WheelColumn(
                        items = dayLabels,
                        selectedIndex = dayPos,
                        onSelected = { dayPos = it },
                        modifier = Modifier.weight(1f),
                    )

                    Text(
                        text = "/",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // 开始节
                    WheelColumn(
                        items = periodLabels,
                        selectedIndex = startPos,
                        onSelected = ::setStart,
                        modifier = Modifier.weight(1.2f),
                    )

                    Text(
                        text = "-",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // 结束节
                    WheelColumn(
                        items = periodLabels,
                        selectedIndex = endPos,
                        onSelected = ::setEnd,
                        modifier = Modifier.weight(1.2f),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = summary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(dayPos + 1, startIndex, endIndex) }) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 一根竖向滚轮
 *
 * ## 它怎么工作
 *
 * 1. 滚轮是一个 [LazyColumn]，每项固定高度（[WHEEL_ITEM_HEIGHT]）
 * 2. 上下滑时实时找出**最靠近视口中心**的那一项，通知父层（高亮跟着手指走）
 * 3. 松手后 [androidx.compose.foundation.lazy.LazyListState.animateScrollToItem] 吸附到整格
 * 4. 点某一项 = 直接选中 + 吸附
 *
 * 为什么不用 `rememberSnapFlingBehavior`：那是 Compose 1.7 才有的 API，
 * 这个项目锁在 BOM 2024.02.02（1.6.3）—— 自己算吸附反而更稳。
 *
 * @param items 选项文案（**顺序即滚轮顺序**）
 * @param selectedIndex 当前选中项的下标（**以父层为准** —— 父层有联动约束）
 * @param onSelected 选中项变化时回调（下标）
 */
@Composable
private fun WheelColumn(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lastIndex = (items.size - 1).coerceAtLeast(0)
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = selectedIndex.coerceIn(0, lastIndex),
    )
    val scope = rememberCoroutineScope()

    // LaunchedEffect 只以 listState 为 key —— selectedIndex / onSelected 是「活的」，
    // 用 rememberUpdatedState 拿最新的，否则滚动中比的是旧值。
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelected by rememberUpdatedState(onSelected)

    // 滚动中：中心项实时同步给父层；松手：吸附到整格
    LaunchedEffect(listState) {
        snapshotFlow {
            val layout = listState.layoutInfo
            Triple(
                listState.isScrollInProgress,
                layout.viewportStartOffset + layout.viewportSize.height / 2,
                layout.visibleItemsInfo,
            )
        }.collect { (scrolling, center, visible) ->
            if (visible.isEmpty()) return@collect
            val closest = visible.minByOrNull { abs(it.offset + it.size / 2 - center) }
                ?.index
                ?: return@collect
            if (scrolling) {
                if (closest != currentSelected) currentOnSelected(closest)
            } else if (closest != listState.firstVisibleItemIndex ||
                listState.firstVisibleItemScrollOffset != 0
            ) {
                listState.animateScrollToItem(closest)
            }
        }
    }

    // 父层改了选中项（联动推的 / 外部设的）→ 滚轮跟过去
    LaunchedEffect(selectedIndex) {
        if (!listState.isScrollInProgress) {
            val target = selectedIndex.coerceIn(0, lastIndex)
            if (target != listState.firstVisibleItemIndex) {
                listState.animateScrollToItem(target)
            }
        }
    }

    Box(
        modifier = modifier
            .height(WHEEL_VISIBLE_HEIGHT)
            .clip(RoundedCornerShape(10.dp)),
    ) {
        // 中间那一格的底色（画在滚轮**下面**，字浮在上面）
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(WHEEL_ITEM_HEIGHT)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(8.dp),
                ),
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = WHEEL_PADDING),
        ) {
            itemsIndexed(items) { index, label ->
                val isSelected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(WHEEL_ITEM_HEIGHT)
                        .clickable {
                            currentOnSelected(index)
                            scope.launch { listState.animateScrollToItem(index) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = if (isSelected) {
                            MaterialTheme.typography.titleMedium
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

/** 滚轮里一项的高度（dp） */
private val WHEEL_ITEM_HEIGHT = 40.dp

/** 滚轮可见高度（dp）—— 显示三行：上一项 / 当前项 / 下一项 */
private val WHEEL_VISIBLE_HEIGHT = WHEEL_ITEM_HEIGHT * 3

/** 上下留白（dp）—— 让第一项也能滚到中间 */
private val WHEEL_PADDING = WHEEL_ITEM_HEIGHT
