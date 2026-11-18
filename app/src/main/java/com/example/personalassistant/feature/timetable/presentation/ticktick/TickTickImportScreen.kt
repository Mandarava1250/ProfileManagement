package com.example.personalassistant.feature.timetable.presentation.ticktick

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.personalassistant.core.ui.components.AppTopBar
import com.example.personalassistant.feature.timetable.domain.ticktick.TickTickCourseDraft
import com.example.personalassistant.feature.timetable.domain.ticktick.TickTickSkippedTask

/**
 * 从滴答清单导入课程
 *
 * ## 页面长什么样
 *
 * 1. **空闲**：说明怎么从滴答清单导出 JSON + 「选择文件」按钮
 * 2. **预览**：识别到的课程（勾选）+ 跳过的任务（折叠）+ 底部选学期 + 「导入 N 门课」
 * 3. **完成**：导进去几门课 + 「完成」按钮
 *
 * ## 为什么一定要先预览
 *
 * 滴答清单里混着购物清单、待办、复习计划…… 一把梭写进课表是不可接受的。
 * 用户得先看见「我导进来了什么」再决定要不要写进课表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TickTickImportScreen(
    onBack: () -> Unit,
    viewModel: TickTickImportViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // SAF 选文件：滴答清单 App → 设置 → 备份 → 导出 JSON
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        // 用户取消 = uri 为 null，什么都不做（留在当前页）
        uri?.let { viewModel.onFileSelected(it) }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("从滴答清单导入") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        bottomBar = {
            // 只有预览态才有底栏 —— 其余状态的内容就是「选文件 / 看结果」
            if (state.stage == TickTickImportStage.PREVIEW) {
                ImportBottomBar(
                    semesters = state.semesters,
                    selectedSemester = state.semester,
                    selectedCount = state.selectedCount,
                    canImport = state.canImport,
                    onSelectSemester = viewModel::setSemester,
                    onImport = { viewModel.importSelected() },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (state.stage) {
                TickTickImportStage.IDLE -> IdleContent(
                    onPickFile = { launcher.launch(PICK_MIME_TYPES) },
                )

                TickTickImportStage.PARSING -> BusyContent("正在读文件并解析…")

                TickTickImportStage.PREVIEW -> PreviewContent(
                    state = state,
                    onToggle = viewModel::toggleCourse,
                )

                TickTickImportStage.IMPORTING -> BusyContent("正在导入…")

                TickTickImportStage.DONE -> DoneContent(
                    courseCount = state.importedCourseCount,
                    sessionCount = state.importedSessionCount,
                    onDone = onBack,
                )

                TickTickImportStage.ERROR -> ErrorContent(
                    message = state.errorMessage,
                    onRetry = { launcher.launch(PICK_MIME_TYPES) },
                )
            }
        }
    }

    // ====== 时间冲突：「仍然导入」确认框 ======
    //
    // 只有**时间冲突**才弹这个框；文件不对之类的错误直接显示在页面上。
    state.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissConflict() },
            title = { Text("时间冲突") },
            text = {
                Column {
                    Text(
                        text = conflict.summary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "仍然导入会把冲突的课程一起写进课表。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.importSelected(force = true) }) {
                    Text("仍然导入")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissConflict() }) {
                    Text("取消")
                }
            },
        )
    }
}

/**
 * SAF 允许的 mime 类型
 *
 * 滴答清单导出的是 `.json`，但各家文件管理器（尤其国产 ROM 的「全部文件」页）
 * 可能把它报成 `text/plain` 甚至 `application/octet-stream` ——
 * 只写 `application/json` 的话，用户明明看到了那个文件却选不到。
 * 所以最后放一个通配符兜底：宁可让用户多划两下，也别让他「明明有文件却选不了」。
 */
private val PICK_MIME_TYPES = arrayOf("application/json", "text/plain", "*/*")

/** 空闲态：告诉用户怎么导出 + 选文件 */
@Composable
private fun IdleContent(onPickFile: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "从滴答清单导入课程",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "1. 滴答清单 App → 设置 → 备份 → 导出 JSON\n" +
                        "2. 在这里选那个 .json 文件\n" +
                        "3. 勾选要导入的课程，导入到某个学期",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = onPickFile) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("选择文件")
        }
    }
}

/** 解析中 / 导入中：转圈 + 一句话 */
@Composable
private fun BusyContent(message: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** 预览态：识别到的课程（可勾选）+ 跳过的任务（折叠） */
@Composable
private fun PreviewContent(
    state: TickTickImportUiState,
    onToggle: (Int) -> Unit,
) {
    val preview = state.preview ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                text = "识别到 ${preview.courseCount} 门课 · ${preview.sessionCount} 个课时，勾选要导入的：",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(preview.courses) { index, draft ->
            CourseCheckCard(
                draft = draft,
                checked = index in state.selectedIndices,
                onToggle = { onToggle(index) },
            )
        }
        if (preview.skipped.isNotEmpty()) {
            item {
                SkippedSection(skipped = preview.skipped)
            }
        }
    }
}

/**
 * 一门课的可勾选卡片
 *
 * 摘要写成「3 个课时 · 第1-18周 · 杨海 · 泰贤A204」——
 * 用户要靠这一行判断这门课对不对，字段缺一个他就得多点进去看一次。
 */
@Composable
private fun CourseCheckCard(
    draft: TickTickCourseDraft,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() },
        colors = CardDefaults.cardColors(
            containerColor = if (checked) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = draft.title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = draft.summary(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 跳过的任务（默认收起）
 *
 * 收起是因为绝大多数情况没人在意「跳过了什么」；
 * 但必须留着入口 —— 用户会发现「我滴答清单里有 8 门课，怎么只识别出 5 门」。
 */
@Composable
private fun SkippedSection(skipped: List<TickTickSkippedTask>) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("跳过了 ${skipped.size} 个任务")
        }
        if (expanded) {
            skipped.forEach { task ->
                Text(
                    text = "${task.title} · ${task.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                )
            }
        }
    }
}

/** 底部：选学期 + 「导入 N 门课」 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportBottomBar(
    semesters: List<String>,
    selectedSemester: String,
    selectedCount: Int,
    canImport: Boolean,
    onSelectSemester: (String) -> Unit,
    onImport: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (semesters.isEmpty()) {
                // 没有学期 = 课程落不进任何学期，课表上根本看不到它们 —— 得说清楚
                Text(
                    text = "还没有学期 —— 先去「课表设置」建一个，导入的课才有地方放",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    text = "导入到哪个学期",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    semesters.forEach { name ->
                        FilterChip(
                            selected = name == selectedSemester,
                            onClick = { onSelectSemester(name) },
                            label = { Text(name) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onImport,
                enabled = canImport,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("导入 $selectedCount 门课")
            }
        }
    }
}

/** 导入完成：告诉用户导进去多少 + 「完成」 */
@Composable
private fun DoneContent(
    courseCount: Int,
    sessionCount: Int,
    onDone: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "导入完成",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "已导入 $courseCount 门课 · $sessionCount 个课时",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onDone) {
            Text("完成")
        }
    }
}

/** 出错：说人话 + 「重新选择」 */
@Composable
private fun ErrorContent(
    message: String?,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = message ?: "出了点问题，换个文件试试？",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRetry) {
            Text("重新选择")
        }
    }
}

/**
 * 一门课的一行摘要
 *
 * 周次空串 = 全学期 —— 直接写「全学期」，比留个空白让用户猜要好。
 */
private fun TickTickCourseDraft.summary(): String = listOf(
    "${sessions.size} 个课时",
    if (weeks.isBlank()) "全学期" else "第${weeks}周",
    teacher.takeIf { it.isNotBlank() },
    location.takeIf { it.isNotBlank() },
).filterNotNull().joinToString(" · ")
