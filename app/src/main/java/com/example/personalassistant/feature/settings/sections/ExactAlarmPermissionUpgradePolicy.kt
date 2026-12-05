package com.example.personalassistant.feature.settings.sections

/**
 * 「精确闹钟权限刚被打开 → 要不要把已排的闹钟重排一遍」的判定（**纯函数**）。
 *
 * ## 为什么需要它
 *
 * 精确闹钟权限是在**排闹钟的那一刻**问的：
 * `AlarmManager.canScheduleExactAlarms()` 为 false 时排的是 `set()`（非精确），
 * Doze 下可能被推迟几十分钟。
 *
 * 所以用户在系统设置里把开关打开之后，**已经排好的闹钟仍然是非精确的** ——
 * 卡片写着「已开启 —— 提醒会准时送达」，实际提醒还是迟到的，用户以为修好了，其实没有。
 *
 * 修法是：检测到「false → true」这个**跳变**时，把三类闹钟全部重排一遍。
 * 而「什么算跳变」这条判定如果只写在 Composable 里，就**一行都测不了**
 * （Compose 层测不出「上一次读到的是什么」这种状态）。
 *
 * 抽成纯函数之后就能被 JVM 单测钉死 —— 跟
 * [com.example.personalassistant.core.notification.ExactAlarmPermissionHelper.canScheduleExact]
 * 是同一套写法：Android API 那一层留在外面，分支判断本身留在里面。
 *
 * ## 判定规则
 *
 * **只有「上一次是 false、本次是 true」才升级。**
 *
 * - `false → true`：用户刚打开开关 → 升级 ✓
 * - `null → true`：首次读到的就是「已开启」（比如用户在 App 关闭时开的开关）→
 *   本次会话**没有观察到跳变** → 不升级（见下方「已知缺口」）
 * - `true → true`：本来就是开的 → 不升级（升级了也是白升级）
 * - `true → false`：用户把开关关掉了 → 不升级（关掉之后更不可能排精确闹钟）
 * - `false → false`：没变 → 不升级
 *
 * ## 已知缺口（不在本次修复范围内）
 *
 * 「用户在 App 关闭期间打开开关」这一种情况，本会话观察不到跳变 → 不会触发升级；
 * 已排的非精确闹钟要等到下一次**开机**（`BootReceiver` 会全量重排）才会被纠正。
 * 彻底解决需要「App 启动时若已有精确闹钟权限就重排一次」，那属于启动链路，不在本卡片范围内。
 *
 * @param previous 上一次读到的权限状态；null = 还没读到（正在读）
 * @param current 本次读到的权限状态；null = 还没读到（正在读）
 * @return true = 需要把已排的闹钟重排一遍（升级成精确闹钟）
 */
fun shouldUpgradeExactAlarms(previous: Boolean?, current: Boolean?): Boolean =
    previous == false && current == true
