package com.example.personalassistant.feature.me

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.personalassistant.R
import com.example.personalassistant.navigation.BottomTab
import com.example.personalassistant.core.ui.components.BigTitleHeader
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.core.ui.components.SectionLabel
import com.example.personalassistant.core.ui.components.SectionCaption
import com.example.personalassistant.core.ui.components.ThinDivider
import com.example.personalassistant.core.ui.components.ThinProgressBar
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.feature.me.domain.usecase.GpaReverseResult
import com.example.personalassistant.feature.me.presentation.MeUiState
import com.example.personalassistant.feature.me.presentation.MeViewModel
import com.example.personalassistant.feature.profile.presentation.accountswitcher.AccountSwitcherViewModel
import com.example.personalassistant.feature.settings.theme.ThemeMode
import com.example.personalassistant.feature.settings.theme.ThemeViewModel
import com.example.personalassistant.navigation.Screen

/**
 * 主题模式的中文名。
 *
 * ThemeMode 本身只有存储用的 key，中文名留在 UI 层 ——
 * 枚举是数据模型，不该知道界面上的字怎么写。
 */
private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
    else -> "跟随系统"
}

/**
 * 「我」页（Phase 12 → Phase 26 重画）
 *
 * 内容：
 * 1. **档案大卡**：64dp 头像 + 名字 + 账户名副行
 * 2. **GPA 区块**：38sp 细字重大数字 + 3dp 进度条 + 底部左右两段小字
 * 3. **学业**：目标 GPA 输入 + GF 反推
 * 4. **外观 / 数据与账户 / 关于**：三组纯文字入口行
 * 5. **个人陈述**
 *
 * ## 档案卡的数据从哪来
 *
 * 用的是**现有数据**：账户名 + 头像 URI，都来自 `UserProfileEntity`。
 * 这里刻意不给「个人档案」加新的数据库字段（要改 Entity + Room 迁移），
 * 也不做假的姓名/学号 —— 宁可只显示账户名，也不显示编出来的信息。
 * 头像没有就退化成「首字色块」。
 */
@Composable
fun MeScreen(
    navController: NavController,
    viewModel: MeViewModel = hiltViewModel(),
    // 账户清单（名字 + 头像）复用账户切换条的状态，不另起一条流
    accountSwitcherViewModel: AccountSwitcherViewModel = hiltViewModel(),
    // 外观组的右侧当前值（主题模式 / 主题色 / 背景）也复用同一份偏好
    themeViewModel: ThemeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val accountState by accountSwitcherViewModel.state.collectAsStateWithLifecycle()
    val themePrefs by themeViewModel.themePreferences.collectAsStateWithLifecycle()

    val currentAccount = accountState.accounts.firstOrNull { it.id == accountState.currentAccountId }

    Scaffold(
        topBar = {
            BigTitleHeader(
                title = "我的",
                // Phase 14：「我」是二级页（从底栏「更多」进入），返回箭头是合理出口
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    // 搜索入口放在顶栏 —— 与清单页保持一致，不藏进「更多」里
                    IconButton(onClick = { navController.navigate(Screen.GlobalSearch.route) }) {
                        Icon(Icons.Rounded.Search, contentDescription = "搜索")
                    }
                },
            )
        },
    ) { padding ->
        MeContent(
            padding = padding,
            state = state,
            accountName = currentAccount?.name.orEmpty(),
            avatarUri = currentAccount?.avatarUri,
            accountCount = accountState.accounts.size,
            themeModeLabel = themeModeLabel(themePrefs.themeMode),
            primaryColorLabel = if (themePrefs.primaryColor == null) "默认蓝" else "自定义",
            backgroundLabel = themePrefs.backgroundStyle.label,
            onGpaTargetTextChange = viewModel::updateGpaTarget,
            onResumeChange = viewModel::updateResumeText,
            onAppearanceClick = { navController.navigate(Screen.Appearance.route) },
            onGpaRuleClick = { navController.navigate(Screen.EditGpaRule.route) },
            // Phase 32 G3：GPA 空状态的出口（成绩在课表里录）
            onGoTimetable = { navController.navigate(BottomTab.Timetable.screen.route) },
            onSettingsClick = { navController.navigate(Screen.Settings.route) },
        )
    }
}

@Composable
private fun MeContent(
    padding: PaddingValues,
    state: MeUiState,
    accountName: String,
    avatarUri: String?,
    accountCount: Int,
    themeModeLabel: String,
    primaryColorLabel: String,
    backgroundLabel: String,
    onGpaTargetTextChange: (Double) -> Unit,
    onResumeChange: (String) -> Unit,
    onAppearanceClick: () -> Unit,
    onGpaRuleClick: () -> Unit,
    /** Phase 32 G3：跳课表（在课表里录入学分与成绩） */
    onGoTimetable: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    var showGpaTargetDialog by remember { mutableStateOf(false) }
    var showResumeDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState()),
    ) {
        ProfileCard(name = accountName, avatarUri = avatarUri, accountCount = accountCount)

        GpaBlock(state = state, onGoTimetable = onGoTimetable)

        SectionCaption("学业")
        GroupEntryRow(
            title = "GPA 目标",
            value = formatGpaText(state.gpaTarget),
            icon = { MeRowIcon(Icons.Rounded.TrackChanges) },
            onClick = { showGpaTargetDialog = true },
        )
        GroupEntryRow(
            title = "GPA 规则",
            value = "${"%.1f".format(state.gpaRule.scaleMax)} 分制",
            icon = { MeRowIcon(Icons.Rounded.ShowChart) },
            onClick = onGpaRuleClick,
        )

        SectionCaption("外观")
        GroupEntryRow(
            title = "主题模式",
            value = themeModeLabel,
            icon = { MeRowIcon(Icons.Rounded.WbSunny) },
            onClick = onAppearanceClick,
        )
        GroupEntryRow(
            title = "主题色",
            value = primaryColorLabel,
            icon = { MeRowIcon(Icons.Rounded.Palette) },
            onClick = onAppearanceClick,
        )
        GroupEntryRow(
            title = "背景",
            value = backgroundLabel,
            icon = { MeRowIcon(Icons.Rounded.MenuBook) },
            onClick = onAppearanceClick,
        )

        SectionCaption("数据与账户")
        GroupEntryRow(
            title = "记账账户",
            value = "$accountCount 个",
            icon = { MeRowIcon(Icons.Rounded.AccountBalanceWallet) },
            onClick = onSettingsClick,
        )
        GroupEntryRow(
            title = "备份与恢复",
            icon = { MeRowIcon(Icons.Rounded.Security) },
            onClick = onSettingsClick,
        )

        SectionCaption("关于")
        DangerEntryRow(title = "清除全部数据", onClick = onSettingsClick)

        SectionCaption("个人陈述")
        StatementRow(
            text = state.resumeText.ifBlank { "写点什么……比如目标、兴趣、特长、待办都行" },
            isPlaceholder = state.resumeText.isBlank(),
            onClick = { showResumeDialog = true },
        )
        Spacer(Modifier.height(30.dp))
    }

    if (showGpaTargetDialog) {
        GpaTargetDialog(
            target = state.gpaTarget,
            scaleMax = state.gpaRule.scaleMax,
            onConfirm = {
                onGpaTargetTextChange(it)
                showGpaTargetDialog = false
            },
            onDismiss = { showGpaTargetDialog = false },
        )
    }
    if (showResumeDialog) {
        ResumeEditDialog(
            text = state.resumeText,
            onChange = onResumeChange,
            onDismiss = { showResumeDialog = false },
        )
    }
}

/**
 * 档案大卡：64dp 圆形头像 + 名字 + 账户名副行。
 *
 * 没有头像时退化成「首字色块」：用户没设头像是常态，
 * 画一个灰色人形图标会让这一屏看起来像「资料没填」，而不是「这就是你」。
 */
@Composable
private fun ProfileCard(
    name: String,
    avatarUri: String?,
    accountCount: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(LocalAppSurfaces.current.paper),
            contentAlignment = Alignment.Center,
        ) {
            if (!avatarUri.isNullOrBlank()) {
                AsyncImage(
                    model = avatarUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape),
                )
            } else {
                Text(
                    text = name.take(1).ifBlank { "·" },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name.ifBlank { "未命名账户" },
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "记账账户 · 共 $accountCount 个",
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/**
 * GPA 区块：v3 的三格数据条（当前 GPA / 加权平均分 / 已修学分）。
 */
@Composable
private fun GpaBlock(
    state: MeUiState,
    onGoTimetable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = state.gpaSummary
    val target = state.gpaTarget

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = LocalAppSurfaces.current.divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            GpaStatCell(
                label = "当前 GPA",
                value = summary?.let { "%.2f".format(it.gpa) } ?: "—",
                suffix = "/ ${"%.1f".format(target)}",
                modifier = Modifier.weight(1f),
            )
            GpaStatCell(
                label = stringResource(R.string.me_weighted_average_score),
                value = state.weightedAverageScore?.let { "%.2f".format(it) }
                    ?: stringResource(R.string.me_weighted_empty),
                modifier = Modifier.weight(1f),
            )
            GpaStatCell(
                label = "已修学分",
                value = summary?.let { "%.1f".format(it.totalCredits) } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = LocalAppSurfaces.current.divider)
        if (summary == null) {
            TextButton(
                onClick = onGoTimetable,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.me_gpa_go_record),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

/** GPA 区的一格数据（滴答式三格数据条）。 */
@Composable
private fun GpaStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.outline,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 19.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (suffix != null) {
                Text(
                    text = " $suffix",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

/**
 * 危险操作行 —— 与 [GroupEntryRow] 同一套排版，只是文字是红的。
 *
 * 之所以不复用 GroupEntryRow：它没有颜色槽，而破坏性操作必须是红的
 * （红色是这套方案里唯一的「危险」信号，不能省）。
 */
@Composable
private fun DangerEntryRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                style = AppRowTitle,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp),
            )
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = LocalAppSurfaces.current.divider,
        )
    }
}

@Composable
private fun MeRowIcon(icon: ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(20.dp),
    )
}

@Composable
private fun StatementRow(
    text: String,
    isPlaceholder: Boolean,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isPlaceholder) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = LocalAppSurfaces.current.divider,
        )
    }
}

@Composable
private fun GpaTargetDialog(
    target: Double,
    scaleMax: Double,
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(target) { mutableStateOf(formatGpaText(target)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GPA 目标") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("目标 GPA（0.0 - ${"%.1f".format(scaleMax)}）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    text.toDoubleOrNull()?.let(onConfirm) ?: onDismiss()
                },
                enabled = text.toDoubleOrNull() != null,
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ResumeEditDialog(
    text: String,
    onChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("个人陈述") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = onChange,
                placeholder = { Text("写点什么……比如目标、兴趣、特长、待办都行") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

/**
 * 目标 GPA 输入框：数字键盘 + 解析后回写
 *
 * 设计：本地维护 text 字符串以容忍"3."这种半成品；onValueChange 只把解析成功的 Double 回调
 */
@Composable
private fun GpaTargetTextField(
    target: Double,
    scaleMax: Double,
    onTargetChange: (Double) -> Unit,
) {
    var text by remember(target) { mutableStateOf(formatGpaText(target)) }
    OutlinedTextField(
        value = text,
        onValueChange = { newText ->
            text = newText
            newText.toDoubleOrNull()?.let { onTargetChange(it) }
        },
        label = { Text("目标 GPA（0.0 - ${"%.1f".format(scaleMax)}）") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun formatGpaText(v: Double): String {
    // 4.0 写成 "4"，4.50 写成 "4.5"，避免无意义零
    return if (v == v.toLong().toDouble()) v.toLong().toString()
    else "%.2f".format(v).trimEnd('0').trimEnd('.')
}

/**
 * 加权统计卡（Phase 30）：加权平均分 + 加权绩点
 *
 * ## 为什么文案要说清是「加权」
 *
 * Phase 32 G2：原来这里写的是「上面的当前 GPA 是**算术平均**（绩点 ÷ 门数）」——
 * **那句话写错了**：GPA 从来就是学分加权的（Σ(学分×绩点) / Σ学分），
 * 不是算术平均。用户看的文案跟实现对不上，是误导。
 *
 * 现在这张卡片只展示「加权平均分」一个数 —— 它的口径是「只统计录了成绩的课」，
 * 和 GPA（含没录成绩但填了绩点的课）本来就是不同的两个口径，不应该并排着放。
 *
 * ## 没有数据时显示「暂无」而不是 0
 *
 * 「加权平均分 0.00」和「**还没录过成绩**」是两件事。
 * 显示 0 会让用户以为自己是 0 分 —— 那是误导。
 */
@Composable
private fun WeightedStatsCard(
    averageScore: Double?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                color = LocalAppSurfaces.current.paper,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.me_weighted_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row {
            WeightedValue(
                label = stringResource(R.string.me_weighted_average_score),
                value = averageScore?.let {
                    stringResource(R.string.me_weighted_score_value, it)
                } ?: stringResource(R.string.me_weighted_empty),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.me_weighted_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 加权统计卡里的一个「标签 + 数值」 */
@Composable
private fun WeightedValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * GF 反推结果卡：按 [GpaReverseResult] 5 条规则给文案
 */
@Composable
private fun ReverseResultCard(result: GpaReverseResult?, hasGpa: Boolean) {
    val (text, color) = when {
        !hasGpa -> "填入课程学分后自动反推" to MaterialTheme.colorScheme.onSurfaceVariant
        result == null -> "暂无数据" to MaterialTheme.colorScheme.onSurfaceVariant
        else -> when (result) {
            is GpaReverseResult.Achieved ->
                "目标可达：未来课程平均需要 ≥ ${"%.2f".format(result.gpa)}" to MaterialTheme.colorScheme.primary
            is GpaReverseResult.Trivial ->
                "目标在给定学分内很容易达到（所需 ${"%.2f".format(result.requiredGpa)} < 最低 ${"%.2f".format(result.minRequired)}）" to MaterialTheme.colorScheme.tertiary
            is GpaReverseResult.Impossible ->
                "在给定学分内目标不可达（需要 ${"%.2f".format(result.requiredGpa)} > 最高 ${"%.2f".format(result.maxAchievable)}）" to MaterialTheme.colorScheme.error
            GpaReverseResult.NoFutureCredits ->
                "无法反推：未来纳入绩点学分为 0" to MaterialTheme.colorScheme.onSurfaceVariant
            is GpaReverseResult.InvalidInput ->
                "输入数据非法：${result.reason}" to MaterialTheme.colorScheme.error
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = LocalAppSurfaces.current.paper,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            )
            .padding(16.dp),
    ) {
        Text(
            text = "GF 反推（按 GpaRule）",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}
