package com.example.personalassistant.core.notification

/**
 * 通知权限的**显式状态模型**。
 *
 * ## 为什么要有它
 *
 * 以前这块只有一个布尔量 `notificationPermissionAsked`（DataStore）：
 * 「询问过」= true（不管同意还是拒绝）。后果是：
 * - 用户拒绝过一次 → 标志变 true → 之后所有启动都在 Gate 里直接 return，
 *   再也不会弹窗、也不会跳设置页 —— **永久拒绝后没有任何恢复入口**；
 * - 「拒绝但还能再问一次」和「系统已禁止、再也问不了」这两种情况被混为一谈。
 *
 * 现在把状态显式建模成 4 态，每一态对应明确的后续动作：
 *
 * | 状态 | 含义 | 后续动作 |
 * |---|---|---|
 * | [GRANTED] | 已授权（SDK < 33 也归这里） | 什么都不做 |
 * | [NOT_ASKED] | 从没问过 | 弹一次系统权限框 |
 * | [DENIED] | 拒绝过，但系统还允许再问一次 | 展示引导横幅，不再自动弹窗 |
 * | [PERMANENTLY_DENIED] | 系统已禁止，再也弹不出框 | 展示引导横幅 + 「去开启」跳系统通知设置页 |
 *
 * ## 纯逻辑（可 JVM 单测）
 *
 * 推导函数 [derive] **不碰任何 Android API** —— `sdkInt` / `isGranted` /
 * `alreadyAsked` / `shouldShowRationale` 全部由调用方传入。
 * 这样 JVM 单测不需要 Robolectric 也能覆盖全部分支。
 */
enum class NotificationPermissionState {

    /** 已授权 —— 通知可以正常送达。 */
    GRANTED,

    /** 从没询问过 —— 可以（且应该）弹一次系统权限框。 */
    NOT_ASKED,

    /** 用户明确拒绝过 —— 系统还允许再问一次（`shouldShowRationale` 为 true）。 */
    DENIED,

    /**
     * 系统已禁止本应用再弹权限框 —— 只能靠「去系统设置页」恢复。
     *
     * 典型成因：用户拒绝过两次、或在系统设置里勾了「不再询问」。
     */
    PERMANENTLY_DENIED,
    ;

    /** 还能不能再弹系统权限框。 */
    val canRequestSystemDialog: Boolean
        get() = this == NOT_ASKED || this == DENIED

    /** 是不是只能靠「去系统设置页」恢复。 */
    val needsSettingsPage: Boolean
        get() = this == PERMANENTLY_DENIED

    companion object {

        /** Android 13（TIRAMISU）—— 通知权限运行时申请从这一版开始。 */
        const val ANDROID_13_SDK_INT = 33

        /**
         * 推导当前的通知权限状态。
         *
         * 规则（按顺序）：
         * 1. `sdkInt < 33` → [GRANTED]（旧版本没有这个运行时权限）
         * 2. `isGranted` → [GRANTED]
         * 3. 没询问过（`alreadyAsked == false`）→ [NOT_ASKED]
         * 4. 询问过 + `!granted` + `shouldShowRationale == true` → [DENIED]（还能再问一次）
         * 5. 询问过 + `!granted` + `shouldShowRationale == false` → [PERMANENTLY_DENIED]
         *
         * @param sdkInt `Build.VERSION.SDK_INT`（作为参数传入，保证本函数不依赖 Android API）
         * @param isGranted 当前是否已授权
         * @param alreadyAsked 本 App 是否已经询问过（DataStore 里的持久化标志）
         * @param shouldShowRationale `ActivityCompat.shouldShowRequestPermissionRationale` 的结果
         */
        fun derive(
            sdkInt: Int,
            isGranted: Boolean,
            alreadyAsked: Boolean,
            shouldShowRationale: Boolean,
        ): NotificationPermissionState = when {
            sdkInt < ANDROID_13_SDK_INT -> GRANTED
            isGranted -> GRANTED
            !alreadyAsked -> NOT_ASKED
            shouldShowRationale -> DENIED
            else -> PERMANENTLY_DENIED
        }
    }
}
