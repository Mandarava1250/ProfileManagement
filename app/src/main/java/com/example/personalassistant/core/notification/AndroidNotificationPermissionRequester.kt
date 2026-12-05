package com.example.personalassistant.core.notification

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicLong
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
     * ## ⚠️ Phase 32：陈旧结果的三处堵漏
     *
     * 真实的失败路径：调用方先 `launcher.launch(...)` → launcher 回调稍后到达
     * → `bridge.set()` 找不到等待者 → **陈旧值滞留**在 pending 里。
     * 下一次点「重新询问」时，`register()` 会把这个陈旧值当成本次结果取走 →
     * 立刻返回旧结果 → 若旧值是 `false`，UI 会把用户弹到系统设置页，
     * 而他其实刚在弹窗里点了「允许」。
     *
     * 三处堵漏（详见 [awaitPermissionResult]）：
     * 1. **代次序号**：`beginRequest()` 让上一轮遗留的暂存结果失效；
     * 2. **`isGranted()` 提前返回**时清掉 pending（这次请求不等结果，pending 不该留）；
     * 3. **协程取消**时清掉 pending（这一轮不会再有人等）。
     *
     * @param bridge UI 侧用 rememberLauncherForActivityResult 注册后传入
     */
    suspend fun request(bridge: ActivityResultBridge): Boolean =
        awaitPermissionResult(bridge) { isGranted() }

    // 兼容旧接口（Fake 风格）
    override suspend fun request(): Boolean = isGranted()
}

/**
 * 「等一次权限结果」的**核心流程** —— 从 [AndroidNotificationPermissionRequester] 里抽出来。
 *
 * ## 为什么要抽出来
 *
 * 原实现把「查权限 → 注册等待者 → 收结果」写在一个 Android 类里，
 * 而查权限要碰 `ContextCompat.checkSelfPermission`（Android API）→
 * JVM 单测造不出来，于是这段逻辑**一行都测不了**。
 *
 * 抽出来之后：
 * - Android 侧只剩一行 `awaitPermissionResult(bridge) { isGranted() }`；
 * - 逻辑侧可以传一个假的 `isGranted` lambda，纯 JVM 测。
 *
 * ## 三处堵漏（Phase 32）
 *
 * 1. **代次序号**：每次请求开头调 [ActivityResultBridge.beginRequest]，
 *    上一轮遗留的暂存结果（陈旧值）从此失效 —— [ActivityResultBridge.register]
 *    只接受**当前代次**的结果。
 * 2. **`isGranted()` 提前返回**时调 [ActivityResultBridge.clearPending]：
 *    这次请求不等结果了，pending 里那个值（可能是上一轮的 `false`）不该继续滞留。
 * 3. **协程被取消**时调 [ActivityResultBridge.clearPendingIfGeneration]：
 *    这一轮不会再有人等 → 暂存结果清掉；但**只清自己那一代**，
 *    免得把同一座桥上**新一轮**的结果一起弄丢。
 *
 * @param bridge 结果桥
 * @param isGranted 现在是不是已经授权了（可挂起）
 * @return 用户这次是否授予了权限
 */
suspend fun awaitPermissionResult(
    bridge: ActivityResultBridge,
    isGranted: suspend () -> Boolean,
): Boolean {
    // 新一轮请求：代次 +1 —— 上一轮遗留的暂存结果从此失效
    val generation = bridge.beginRequest()
    if (isGranted()) {
        // 已经授权 → 不用等结果。
        // ⚠️ 但 pending 必须清掉：否则上一次「拒绝」的陈旧值会一直滞留，
        // 下一次请求时被当成本次结果取走。
        bridge.clearPending()
        return true
    }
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
        cont.invokeOnCancellation {
            bridge.clearIfSame(callback)
            // 暂存结果也要清（Phase 32）：这一轮不会再有人等它了。
            // 只清**自己这一代** —— 免得把新一轮的结果弄丢。
            bridge.clearPendingIfGeneration(generation)
        }
    }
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
     *
     * ## ⚠️ Phase 32：为什么必须带「代次序号」
     *
     * 暂存的结果**没有时效**。到达路径明确存在：
     * 调用方先 `launcher.launch(...)`，launcher 回调稍后到达，
     * 而此时 `request()` 还没注册等待者（协程被取消、或走了 `isGranted()` 提前返回）
     * → `set()` 无人等待 → **陈旧值永久滞留**在 pending 里。
     *
     * 下一次点「重新询问」：`register()` 会**无条件**取走这个陈旧值当成本次结果 →
     * 立刻返回旧结果 → 若旧值是 `false`，UI 会把用户弹到系统设置页，
     * 而他其实刚在弹窗里点了「允许」。
     *
     * 所以暂存的结果要带上**它到达时的代次序号**，
     * 而 [register] 只接受**当前代次**的结果 —— 上一轮遗留的陈旧值直接丢弃。
     */
    private val pendingRef = AtomicReference<PendingResult?>(null)

    /**
     * 代次序号：每开始一轮新的请求就 +1。
     *
     * 用 [AtomicLong] 而不是普通 `var`：注册（VM 的协程线程）与投递
     * （launcher 的回调线程）**可能发生在不同线程**。
     */
    private val generationRef = AtomicLong(0L)

    /**
     * 开始一轮新的请求 —— **代次 +1**。
     *
     * 由 [awaitPermissionResult] 在每次请求的开头调用。
     *
     * ⚠️ 调用顺序上的一个硬约束（现状满足，别破坏）：
     * UI 侧的 `launcher.launch(...)` 与 `request(bridge)` 之间**不能有挂起点** ——
     * 否则本轮的结果可能在 `beginRequest()` 之前就到达，
     * 会被算成「上一代」而丢弃，请求方就永远等不到结果。
     * 现状：`launch()` 之后紧接着就是 `request()`（中间的 `register` 是同步执行的），
     * 系统权限框的结果必须经过一次主线程消息循环才回来 —— 来不及插队。
     *
     * @return 本轮的代次号（可传给 [clearPendingIfGeneration] 做定向清理）
     */
    fun beginRequest(): Long = generationRef.incrementAndGet()

    /**
     * 注册一个等待者。
     *
     * @return true = 本次请求**已被接管**（结果会交给这个回调；
     *         如果结果早到，可能在注册时就同步交付了）
     *         false = 已经有别的等待者在等，本次**不接管**
     *         （调用方应当自己收场，不要等一个永远不会来的结果）
     */
    fun register(callback: (Boolean) -> Unit): Boolean {
        val currentGeneration = generationRef.get()
        // 情况 1：结果早到 → 立即交付，不占用 callback 槽
        val early = pendingRef.getAndSet(null)
        if (early != null) {
            if (early.generation == currentGeneration) {
                callback(early.granted)
                return true
            }
            // 代次不匹配 → 这是**上一轮**遗留的陈旧结果（见 pendingRef 的说明），
            // 直接丢弃，继续走正常注册 —— 绝不能把它当成本次的结果交付。
        }
        // 情况 2：正常注册。
        // CAS：已有等待者时**不覆盖** —— 覆盖会让前一个协程永远等不到结果。
        if (!callbackRef.compareAndSet(null, callback)) return false
        // 情况 3：注册与 set() 并发 → 再查一次 pending
        // （set() 可能刚好在 CAS 之前把结果放进了 pending）
        val raced = pendingRef.getAndSet(null)
        if (raced != null && raced.generation == currentGeneration) {
            callbackRef.compareAndSet(callback, null)
            callback(raced.granted)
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
            // 带上**当前代次** —— register 只接受同代次的结果。
            pendingRef.set(PendingResult(generationRef.get(), granted))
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

    /**
     * 清掉**暂存的结果**（不动等待者）。
     *
     * 两种场景要清：
     * 1. `request()` 走了 `isGranted()` 提前返回的分支 —— 这次请求没等结果，
     *    上一次遗留的暂存值不该继续滞留（否则下一次请求会拿到它）。
     * 2. 协程被取消 —— 这一轮不会再有人等结果了。
     */
    fun clearPending() {
        pendingRef.set(null)
    }

    /**
     * 只清掉**指定代次**的暂存结果（别的代次不动）。
     *
     * 协程取消时用这个而不是 [clearPending]：万一同一座桥上已经开始了**新一轮**请求，
     * 把新轮的暂存结果一起清掉就等于把新轮的结果弄丢了。
     */
    fun clearPendingIfGeneration(generation: Long) {
        while (true) {
            val current = pendingRef.get() ?: return
            if (current.generation != generation) return
            if (pendingRef.compareAndSet(current, null)) return
        }
    }

    /** 全清（等待者 + 暂存的结果）。 */
    fun clear() {
        callbackRef.set(null)
        pendingRef.set(null)
    }
}

/**
 * 暂存的「早到」结果 + 它到达时的**代次序号**。
 *
 * 代次用来区分「本轮的结果」与「上一轮遗留的陈旧结果」。
 */
private data class PendingResult(
    val generation: Long,
    val granted: Boolean,
)
