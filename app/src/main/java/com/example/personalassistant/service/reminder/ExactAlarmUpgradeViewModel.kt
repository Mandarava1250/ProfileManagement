package com.example.personalassistant.service.reminder

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.feature.calendar.domain.usecase.RebuildEventRemindersUseCase
import com.example.personalassistant.feature.task.domain.usecase.RebuildTaskRemindersUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 「精确闹钟权限刚被打开 → 把已排的闹钟重排一遍，升级成精确闹钟」。
 *
 * ## 为什么需要这一层
 *
 * 三个走 `AlarmManager` 的调度器在 SDK 31+ 上都会先问
 * `AlarmManager.canScheduleExactAlarms()`：
 * - 有权限 → `setExactAndAllowWhileIdle`（**精确**，准点响）
 * - 没权限 → 降级成 `set()`（**非精确**，Doze 下可能推迟几十分钟）
 *
 * 权限是在**排闹钟的时候**问的 —— 也就是说，用户后来才在系统设置里打开开关，
 * **已经排好的闹钟仍然是非精确的**，提醒照样迟到。
 *
 * 以前只有「开机 / 时区变更 / 编辑课程 / 导入滴答清单」这四处会重排，
 * 从系统设置页回到 App **不重排** → 用户看到卡片变成「已开启 —— 提醒会准时送达」，
 * 实际提醒还是迟到的 —— 他以为修好了，其实没有。
 *
 * 现在由设置页在检测到「false → true」的跳变时调 [upgradeScheduledAlarms]，
 * 把三类闹钟全部重排一遍 → 已排的非精确闹钟被 `cancelAll` + 重新 `setExact` 覆盖。
 *
 * ## 覆盖范围
 *
 * - **课程** → [CourseReminderRescheduler]（`AlarmManager.setExactAndAllowWhileIdle`）
 * - **任务** → [RebuildTaskRemindersUseCase]（同上）
 * - **日程** → [RebuildEventRemindersUseCase]（同上）
 *
 * 任务提醒还有一条 WorkManager 分支（[com.example.personalassistant.feature.task.data.reminder.WorkManagerReminderScheduler]），
 * 那条路与精确闹钟权限**无关**，不受影响。
 *
 * ## 为什么要独立成一个 ViewModel
 *
 * 设置页的 Composable 只认「重排一下」这个动作；
 * 具体怎么取数据、怎么排闹钟，交给这里 —— Composable 里不碰 IO。
 * 跟 [CourseReminderRescheduler] 那层接口是同一个思路。
 */
@HiltViewModel
class ExactAlarmUpgradeViewModel @Inject constructor(
    private val courseReminderRescheduler: CourseReminderRescheduler,
    private val rebuildTaskReminders: RebuildTaskRemindersUseCase,
    private val rebuildEventReminders: RebuildEventRemindersUseCase,
) : ViewModel() {

    private val _upgrading = MutableStateFlow(false)

    /** 正在重排（UI 用它显示「正在重排…」） */
    val upgrading: StateFlow<Boolean> = _upgrading.asStateFlow()

    /**
     * 把已排的闹钟全部重排一遍 —— 从「非精确」升级成「精确」。
     *
     * 幂等：正在重排时重复调用会被忽略（避免用户反复来回切设置页触发多次全量重排）。
     */
    fun upgradeScheduledAlarms() {
        if (_upgrading.value) return
        _upgrading.value = true
        viewModelScope.launch {
            try {
                // 三类**各自独立**：一类失败不连坐其余
                // （跟 BootReceiver 里「每项调度独立 try/catch」是同一个原则）。
                runStep("course") { courseReminderRescheduler.rescheduleAll() }
                runStep("task") { rebuildTaskReminders() }
                runStep("event") { rebuildEventReminders() }
            } finally {
                _upgrading.value = false
            }
        }
    }

    /**
     * 单步执行 + 独立错误捕获。
     *
     * ⚠️ `CancellationException` 必须原样抛出：它的继承链是
     * `IllegalStateException → RuntimeException → Exception`，
     * 会被 `catch (e: Exception)` 吞掉 —— 协程都已经被取消了，
     * 这一步却「看起来正常结束」，行为完全不可预期。
     */
    private suspend fun runStep(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "exact alarm upgrade step '$name' failed: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "ExactAlarmUpgrade"
    }
}
