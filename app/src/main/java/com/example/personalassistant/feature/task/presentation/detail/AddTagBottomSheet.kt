package com.example.personalassistant.feature.task.presentation.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.feature.task.presentation.components.TagCreatePanel
import com.example.personalassistant.feature.task.presentation.util.TagPaletteSource
import kotlinx.coroutines.launch

/**
 * Phase 6c：「添加标签」底部表单（BottomSheet）。
 *
 * - 默认标签建议（工作 / 学习 / 生活 / 重要）
 * - 自定义标签名称 + 6 色板选择（默认 Pink）
 * - 「添加标签」-> onCreateTag(name, colorHex)
 *
 * 输入与选色状态由 [TagCreatePanel] 管理。
 * 由 [com.example.personalassistant.feature.task.presentation.detail.sections.TagSection] 通过 showAddSheet 状态控制显示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTagBottomSheet(
    visible: Boolean,
    paletteSource: TagPaletteSource,
    onDismiss: () -> Unit,
    onCreateTag: (displayName: String, colorHex: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()

    fun dismissSheet() {
        scope.launch {
            sheetState.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { onDismiss() },
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = "新建标签",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))

            TagCreatePanel(
                existingTags = emptyList(),
                onCreate = { displayName, colorHex ->
                    onCreateTag(displayName, colorHex)
                    dismissSheet()
                },
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { dismissSheet() }) {
                    Text("取消")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
