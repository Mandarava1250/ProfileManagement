package com.example.personalassistant.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.AppSwitchRow
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.feature.task.domain.model.TaskTemplateField
import com.example.personalassistant.feature.task.domain.model.includes
import com.example.personalassistant.feature.task.presentation.TaskTemplateSettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskTemplateSettingsScreen(
    onBack: () -> Unit,
    viewModel: TaskTemplateSettingsViewModel = hiltViewModel(),
) {
    val fields by viewModel.fields.collectAsStateWithLifecycle()
    val rows = listOf(
        TemplateFieldRow(TaskTemplateField.TITLE, "标题", Icons.Rounded.Title),
        TemplateFieldRow(TaskTemplateField.DESCRIPTION, "描述", Icons.Rounded.Notes),
        TemplateFieldRow(TaskTemplateField.DATE_TIME, "日期与时间", Icons.Rounded.CalendarMonth),
        TemplateFieldRow(TaskTemplateField.PRIORITY, "优先级", Icons.Rounded.Flag),
        TemplateFieldRow(TaskTemplateField.CATEGORY, "分类", Icons.Rounded.Label),
        TemplateFieldRow(TaskTemplateField.LIST, "清单", Icons.Rounded.FolderOpen),
        TemplateFieldRow(TaskTemplateField.AMOUNT, "金额", Icons.Rounded.AttachMoney),
        TemplateFieldRow(TaskTemplateField.TAGS, "标签", Icons.Rounded.Sell),
        TemplateFieldRow(TaskTemplateField.REPEAT, "重复规则", Icons.Rounded.Repeat),
        TemplateFieldRow(TaskTemplateField.REMINDER, "提醒规则", Icons.Rounded.Alarm),
        TemplateFieldRow(TaskTemplateField.HOLIDAY_STRATEGY, "节假日策略", Icons.Rounded.EventAvailable),
        TemplateFieldRow(TaskTemplateField.SUB_TASKS, "步骤", Icons.Rounded.Checklist),
        TemplateFieldRow(TaskTemplateField.ATTACHMENTS, "附件（保存独立副本）", Icons.Rounded.AttachFile),
    )
    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("任务模板内容") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
        ) {
            item {
                Text(
                    text = "选择保存任务模板时要记录的字段。勾选附件后，模板会保存独立文件副本，套用时再次复制。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            items(rows.size) { index ->
                val row = rows[index]
                AppSwitchRow(
                    icon = row.icon,
                    title = row.label,
                    checked = fields.includes(row.field),
                    onCheckedChange = { viewModel.setIncluded(row.field, it) },
                )
            }
        }
    }
}

private data class TemplateFieldRow(
    val field: TaskTemplateField,
    val label: String,
    val icon: ImageVector,
)
