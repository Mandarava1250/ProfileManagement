package com.example.personalassistant.core.notification

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Phase 5 真实实现：通知权限申请。
 *
 * - [isGranted]：直接 checkSelfPermission
 * - [request]：通过 ActivityResultBridge 拿到结果
 *
 * 为什么不用 [androidx.activity.compose.rememberLauncherForActivityResult] 直接挂在 UI？
 * - ViewModel/UseCase 层不应该依赖 Compose 的 launcher
 * - 需要把请求结果「异步桥」出来，方便业务层在 ViewModel 里 await
 * - 实际 Compose UI 端只需把 ActivityResultBridge 实例传入 rememberLauncherForActivityResult，
 *   然后调 requester.request() 即可
 *
 * 用法：
 * ```
 * val bridge = remember { ActivityResultBridge() }
 * val requester: NotificationPermissionRequester = hiltViewModel<...>().requester
 * val launcher = rememberLauncherForActivityResult(
 *     ActivityResultContracts.RequestPermission(),
 *     bridge::set
 * )
 * LaunchedEffect(Unit) {
 *     val granted = requester.request(launcher)
 * }
 * ```
 */
@Singleton
class AndroidNotificationPermissionRequester @Inject constructor(
    @ApplicationContext private val context: Context,
) : NotificationPermissionRequester {

    override suspend fun isGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 申请通知权限，结果由 [bridge] 桥接返回。
     *
     * ## Phase 2.7：回调的生命周期
     *
     * 以前这里是 `bridge.callback = { ... }` —— 一个**普通属性赋值**，有三个问题：
     *
     * 1. **没有清理**：协程被取消（页面销毁 / scope 被取消）之后，
     *    这个 lambda 仍然挂在 bridge 上。之后任何一次 `set()` 都会去
     *    `resume` 一个**已经失效**的协程。
     * 2. **会被静默覆盖**：同一个 bridge 上如果有两个请求在等，
     *    后一个直接把前一个的回调顶掉 → 前一个协程**永远等不到结果**，
     *    永久挂起。
     * 3. **不是原子的**：`set()` 里「先 invoke 再置 null」两步之间有窗口，
     *    并发投递时可能重复 invoke 或把新注册的回调清掉。
     *
     * 现在改成：
     * - [ActivityResultBridge.register] 用 CAS 注册，**不覆盖**已有等待者
     * - [ActivityResultBridge.set] 用 `getAndSet(null)` **原子地**取走并清空
     * - 协程取消时通过 `invokeOnCancellation` 把**自己那个**回调摘掉
     *
     * @param bridge UI 侧用 rememberLauncherForActivityResult 注册后传入
     */
    suspend fun request(bridge: ActivityResultBridge): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        if (isGranted()) return true
        return suspendCancellableCoroutine { cont ->
            val callback: (Boolean) -> Unit = { granted ->
                if (cont.isActive) cont.resume(granted)
            }
            if (!bridge.register(callback)) {
                // 已经有另一个请求在等 → **不覆盖**它。
                // 覆盖的后果是：那个协程永远等不到结果（挂死）。
                // 这里直接回 false（= 未授权）：宁可少一次弹窗，也不能让调用方挂住。
                cont.resume(false)
                return@suspendCancellableCoroutine
            }
            // 协程被取消（页面销毁 / scope 被取消）→ 把回调摘掉，
            // 别让这个过期回调继续挂在 bridge 上。
            // 用 clearIfSame 而不是 clear：只能摘**自己**那一个，
            // 绝不能把别人的等待者也清掉。
            cont.invokeOnCancellation { bridge.clearIfSame(callback) }
        }
    }

    // 兼容旧接口（Fake 风格）
    override suspend fun request(): Boolean = isGranted()
}

/**
 * Compose / View 层用这个 Bridge 把 launcher 结果回传给 AndroidNotificationPermissionRequester。
 *
 * 用法（Compose）：
 * ```
 * val bridge = remember { ActivityResultBridge() }
 * val launcher = rememberLauncherForActivityResult(
 *     contract = ActivityResultContracts.RequestPermission(),
 *     onResult = { granted -> bridge.set(granted) }
 * )
 * val requester: AndroidNotificationPermissionRequester = ...
 * LaunchedEffect(Unit) {
 *     val granted = requester.request(bridge)
 * }
 * ```
 *
 * ## Phase 2.7：为什么要用 [AtomicReference]
 *
 * 注册（`register`，VM 的协程线程）与投递（`set`，launcher 的回调线程）
 * **可能发生在不同线程**。用普通 `var` 的话：
 * - 看不到另一个线程的更新（可见性问题）
 * - 「检查-再赋值」不是原子的 → 两个线程同时 register 会互相覆盖
 *
 * 用 [AtomicReference] + CAS 之后，这两件事都变成原子的，
 * 而且「只有一个等待者能拿到结果」这条语义也由 `getAndSet` 保证。
 */
class ActivityResultBridge {

    /**
     * 当前注册的等待者。
     *
     * `null` = 没有人在等。
     */
    private val callbackRef = AtomicReference<((Boolean) -> Unit)?>(null)

    /**
     * 「早到」的结果。
     *
     * UI 侧的顺序是 `launcher.launch(...)` → `requester.request(bridge)`，
     * 也就是**先发起、后注册**。如果系统权限框回得够快，
     * 结果会在回调注册**之前**就到达 —— 那时 `set()` 找不到等待者，
     * 结果就被丢弃了，而 `request()` 那个协程会一直挂着
     * （设置页那个「正在询问…」的按钮就永远转圈）。
     *
     * 这里先把结果存下来，等 `register` 时补交付。
     */
    private val pendingResultRef = AtomicReference<Boolean?>(null)

    /**
     * 注册一个等待者。
     *
     * @return true = 本次请求**已被接管**（结果会交给这个回调；
     *         如果结果早到，可能在注册时就同步交付了）
     *         false = 已经有别的等待者在等，本次**不接管**
     *         （调用方应当自己收场，不要等一个永远不会来的结果）
     */
    fun register(callback: (Boolean) -> Unit): Boolean {
        // 情况 1：结果早到 → 立即交付，不占用 callback 槽
        val early = pendingResultRef.getAndSet(null)
        if (early != null) {
            callback(early)
            return true
        }
        // 情况 2：正常注册。
        // CAS：已有等待者时**不覆盖** —— 覆盖会让前一个协程永远等不到结果。
        if (!callbackRef.compareAndSet(null, callback)) return false
        // 情况 3：注册与 set() 并发 → 再查一次 pending
        // （set() 可能刚好在 CAS 之前把结果放进了 pending）
        val raced = pendingResultRef.getAndSet(null)
        if (raced != null) {
            callbackRef.compareAndSet(callback, null)
            callback(raced)
        }
        return true
    }

    /**
     * 投递结果。
     *
     * 用 `getAndSet(null)` **原子地**取走并清空：
     * - 只有一个等待者能拿到结果（并发投递不会重复交付）
     * - 回调在 invoke **之前**就已经被摘掉 → 回调里再触发 `set()` 也不会重复交付
     */
    fun set(granted: Boolean) {
        val callback = callbackRef.getAndSet(null)
        if (callback != null) {
            callback(granted)
        } else {
            // 还没有等待者 → 暂存，等 register() 时补交付
            pendingResultRef.set(granted)
        }
    }

    /**
     * 条件清理：只有当前槽里还是**自己**注册的那个回调时才清掉。
     *
     * 协程取消时用（`invokeOnCancellation`）——
     * 绝不能把别人的回调清掉（那会让另一个还在等的请求永远等不到结果）。
     */
    fun clearIfSame(callback: (Boolean) -> Unit) {
        callbackRef.compareAndSet(callback, null)
    }

    /** 全清（等待者 + 暂存的结果）。 */
    fun clear() {
        callbackRef.set(null)
        pendingResultRef.set(null)
    }
}
