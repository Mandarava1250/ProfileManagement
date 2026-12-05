package com.example.personalassistant.feature.settings.sections

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.example.personalassistant.core.notification.ExactAlarmPermissionHelper
import com.example.personalassistant.service.reminder.ExactAlarmUpgradeViewModel

/**
 * 设置页里的「精确闹钟」卡片。
 *
 * ## 为什么需要它
 *
 * 上课 / 任务 / 日程提醒在 SDK 31+ 上要精确闹钟权限。没给的话，
 * 三个 scheduler 都会**静默降级**成非精确闹钟 —— 闹钟照样响，但可能迟到
 * 几十分钟甚至几小时（Doze 下）。
 *
 * 用户只会觉得「这 App 的提醒不准」，却找不到任何地方去修。
 * 这张卡片把状态摊开，并给出「去开启」的入口。
 *
 * ## 为什么不是「每次进设置页都弹」
 *
 * 精确闹钟权限是**用户可随时撤销**的（不像通知权限那样有「已询问」标志）。
 * 所以这里只展示状态 + 给按钮，不主动跳系统页 ——
 * 跟 [NotificationPermissionSection] 的处理方式一致。
 *
 * ## 状态怎么刷新
 *
 * 用户点「去开启」→ 跳到系统设置 → 改完开关 → 回到 App。
 * 回到 App 时 Activity 会收到 `ON_RESUME` → 这里重新读一次权限状态，
 * 卡片上的文案立刻更新（不用重启 App）。
 *
 * ## ⚠️ Phase 32：权限刚打开时，要**重排**已排的闹钟
 *
 * 精确闹钟权限是在**排闹钟的那一刻**问的：
 * `canScheduleExactAlarms()` 为 false 时排的是 `set()`（非精确）。
 *
 * 所以用户在系统设置里打开开关之后，**已经排好的闹钟仍然是非精确的** ——
 * 提醒照样迟到几十分钟。以前的调用方只有「开机 / 时区变更 / 编辑课程 / 导入滴答清单」，
 * 从系统设置页回到 App **不重排** → 卡片写着「已开启 —— 提醒会准时送达」，
 * 实际提醒还是迟到的 —— 用户以为修好了，其实没有。
 *
 * 现在检测到「false → true」的跳变时调 [ExactAlarmUpgradeViewModel.upgradeScheduledAlarms]，
 * 把课程 / 任务 / 日程三类闹钟全部重排一遍 → 已排的非精确闹钟被
 * `cancelAll` + 重新 `setExactAndAllowWhileIdle` 覆盖。
 */
@Composable
fun ExactAlarmPermissionSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val granted = rememberExactAlarmPermissionState()
    val upgradeViewModel: ExactAlarmUpgradeViewModel = hiltViewModel()
    val upgrading by upgradeViewModel.upgrading.collectAsState()

    // 检测「false → true」的跳变 = 用户刚在系统设置里打开了开关。
    //
    // ⚠️ 用「上一次读到的值」而不是「本次读到的值」来判断：
    // 首次组合时 `granted` 是 null（还在读）→ 读到 false → 用户去设置里打开 → 回到 App
    // → ON_RESUME 重新读 → true。只有「上一次是 false、本次是 true」才是真正的跳变。
    var previousGranted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(granted) {
        val previous = previousGranted
        previousGranted = granted
        // 「什么算跳变」这条判定抽成了纯函数（见 [shouldUpgradeExactAlarms]），
        // 好让 JVM 单测能把它钉死 —— Compose 层测不出「上一次读到的是什么」。
        if (shouldUpgradeExactAlarms(previous, granted)) {
            // 权限刚打开 → 把已排的闹钟升级成精确的
            upgradeViewModel.upgradeScheduledAlarms()
        }
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Alarm, contentDescription = null)
                Spacer8()
                Text("精确闹钟", style = MaterialTheme.typography.titleMedium)
            }
            Spacer8()
            Text(
                text = exactAlarmPermissionLabel(granted),
                style = MaterialTheme.typography.bodySmall,
            )

            // 正在重排时给一句反馈 —— 用户刚开完权限就看到「提醒会准时送达」，
            // 不知道闹钟到底有没有被升级，这一句能让他确认 App 确实动手了。
            if (upgrading) {
                Spacer8()
                Text(
                    text = "正在把已排的提醒升级为精确闹钟…",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            // 已授权（或读状态中）时不显示按钮 —— 没有可点的动作就别占地方
            if (granted != null && !granted) {
                Spacer8()
                OutlinedButton(
                    onClick = { ExactAlarmPermissionHelper.openExactAlarmSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("去开启精确闹钟")
                }
            }
        }
    }
}

/**
 * 订阅「精确闹钟权限状态」。
 *
 * - 首次组合时读一次；
 * - 每次 Activity 回到前台（`ON_RESUME`）**重新读一次** ——
 *   用户在系统设置里打开开关后，回到 App 卡片立刻变成「已开启」。
 *
 * @return null = 还在读（第一次异步读取尚未完成）
 */
@Composable
private fun rememberExactAlarmPermissionState(): Boolean? {
    val context = LocalContext.current
    var granted by remember { mutableStateOf<Boolean?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(refreshTick) {
        granted = ExactAlarmPermissionHelper.canScheduleExact(context)
    }
    return granted
}

/** 状态 → 用户可读文案。 */
private fun exactAlarmPermissionLabel(granted: Boolean?): String = when (granted) {
    null -> "正在读取精确闹钟权限状态…"
    true -> "已开启 —— 上课、任务、日程的提醒会准时送达。"
    false -> "未开启 —— 提醒可能被系统推迟几十分钟甚至更久，" +
        "到系统设置里开启后才会准时。"
}

/** 从 ContextWrapper 链里找出 LifecycleOwner（没有就 null）。 */
private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current != null) {
        if (current is LifecycleOwner) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
