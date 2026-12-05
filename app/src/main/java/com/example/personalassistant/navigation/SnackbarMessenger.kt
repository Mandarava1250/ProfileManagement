package com.example.personalassistant.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * 跨屏提示通道（Phase 31 第五批）
 *
 * ## 解决什么问题
 *
 * 有些提示发生在**页面即将消失**的时刻 ——
 * 例如「深链指向的任务不存在」：任务详情页查不到东西、马上要 `onBack()`，
 * 而它的 Snackbar 是**本屏**的 —— 页面一退，提示也没了。
 *
 * 用户看到的是「闪一下详情页又弹回」——他不知道是通知失效了还是 App 卡了。
 *
 * ## 解法
 *
 * 提示的实现放在 **NavHost 那层**（[AppNavHost]）——
 * 那里的 SnackbarHost 在页面切换时不会被卸掉，
 * 而任意深的页面都能把提示打给它。
 *
 * 实现用 [LocalSnackbarMessenger] 把它下发到子树。
 */
class SnackbarMessenger {

    // 用 Channel 而不是 SharedFlow —— 这是个**踩过的坑**：
    //
    // SharedFlow 在 replay=0 且**当前没有订阅者**时，`tryEmit` 会直接返回 false，
    // 消息被静默丢弃。而提示恰恰可能发生在收集者还没起来的那一瞬间（刚进窗）。
    //
    // Channel 有缓冲：发出去就等着，直到有人来取。
    private val channel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = channel.receiveAsFlow()

    /** 发一条提示 */
    fun show(message: String) {
        channel.trySend(message)
    }
}

/**
 * 让任意深的页面都能拿到跨屏提示通道。
 *
 * 只有 [AppNavHost] 会提供它（页面都在 NavHost 里）。
 */
val LocalSnackbarMessenger = staticCompositionLocalOf<SnackbarMessenger> {
    error("LocalSnackbarMessenger 未提供 —— 页面必须在 AppNavHost 的 CompositionLocalProvider 里")
}
