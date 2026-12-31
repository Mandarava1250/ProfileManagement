package com.example.personalassistant.feature.timetable.presentation.edit.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.personalassistant.feature.timetable.domain.model.Period
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * “节数”齿轮盘：居中的三列滚轮，格式为“周一 / 第 1 节 — 第 2 节”。
 *
 * 三列在同一行独立滑动，当前项对齐到中间一行；开始节与结束节继续联动，
 * 结束节不会早于开始节。
 */
@Composable
fun WeekPeriodPickerDialog(
    periods: List<Period>,
    initialDayOfWeek: Int = 1,
    initialStartIndex: Int = 1,
    initialEndIndex: Int = 1,
    requireExplicitSelection: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (dayOfWeek: Int, startIndex: Int, endIndex: Int) -> Unit,
) {
    if (periods.isEmpty()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("节数") },
            text = { Text("还没有课时表，请先到课表设置里配置。") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
        )
        return
    }

    val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val periodLabels = periods.map { "第 ${it.index} 节" }
    fun posOf(index: Int): Int = periods.indexOfFirst { it.index == index }.coerceAtLeast(0)

    var dayPos by rememberSaveable { mutableStateOf((initialDayOfWeek - 1).coerceIn(0, 6)) }
    var startPos by rememberSaveable { mutableStateOf(posOf(initialStartIndex)) }
    var endPos by rememberSaveable {
        mutableStateOf(posOf(initialEndIndex).coerceAtLeast(posOf(initialStartIndex)))
    }
    var hasInteracted by rememberSaveable { mutableStateOf(!requireExplicitSelection) }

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("节数") },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                WheelColumn(
                    items = dayLabels,
                    selectedIndex = dayPos,
                    onSelected = {
                        dayPos = it
                        hasInteracted = true
                    },
                    modifier = Modifier.weight(1f),
                )
                DialSeparator("/")
                WheelColumn(
                    items = periodLabels,
                    selectedIndex = startPos,
                    onSelected = {
                        setStart(it)
                        hasInteracted = true
                    },
                    modifier = Modifier.weight(1.15f),
                )
                DialSeparator("—")
                WheelColumn(
                    items = periodLabels,
                    selectedIndex = endPos,
                    onSelected = {
                        setEnd(it)
                        hasInteracted = true
                    },
                    modifier = Modifier.weight(1.15f),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = hasInteracted,
                onClick = { onConfirm(dayPos + 1, startIndex, endIndex) },
            ) {
                Text("确定")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun DialSeparator(text: String) {
    Text(
        text = text,
        modifier = Modifier.width(18.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/** 一列齿轮盘：中间一行是当前值，上下各保留一项，松手吸附到整格。 */
@Composable
private fun WheelColumn(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lastIndex = items.lastIndex
    val safeSelected = selectedIndex.coerceIn(0, lastIndex)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeSelected)
    val scope = rememberCoroutineScope()
    val currentSelected by rememberUpdatedState(safeSelected)
    val currentOnSelected by rememberUpdatedState(onSelected)

    LaunchedEffect(Unit) { listState.scrollToItem(safeSelected) }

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
            val closest = visible.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
                ?: return@collect
            if (scrolling) {
                if (closest != currentSelected) currentOnSelected(closest)
            } else if (
                closest != listState.firstVisibleItemIndex ||
                listState.firstVisibleItemScrollOffset != 0
            ) {
                listState.animateScrollToItem(closest)
            }
        }
    }

    LaunchedEffect(safeSelected) {
        if (!listState.isScrollInProgress && safeSelected != listState.firstVisibleItemIndex) {
            listState.animateScrollToItem(safeSelected)
        }
    }

    Column(
        modifier = modifier
            .height(WHEEL_VISIBLE_HEIGHT)
            .clipToBounds(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = WHEEL_ITEM_HEIGHT),
        ) {
            itemsIndexed(items) { index, label ->
                val selected = index == safeSelected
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
                        style = if (selected) {
                            MaterialTheme.typography.titleMedium
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (abs(index - safeSelected) == 1) 0.72f else 0.36f,
                            )
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private val WHEEL_ITEM_HEIGHT = 40.dp
private val WHEEL_VISIBLE_HEIGHT = WHEEL_ITEM_HEIGHT * 3
