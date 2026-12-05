package com.example.personalassistant.navigation

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase 31 第五批：跨屏提示通道
 *
 * 最关键的一条：提示发出的时刻，收集者**可能还没起来**（刚进窗的那一瞬间）。
 * 消息不能因此丢失 —— 否则用户会看到「什么反应都没有」。
 */
class SnackbarMessengerTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `发出去的消息能被订阅者收到`() = runTest {
        val messenger = SnackbarMessenger()
        val received = mutableListOf<String>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            messenger.messages.collect { received += it }
        }

        messenger.show("这条内容已不存在")
        runCurrent()

        assertEquals(listOf("这条内容已不存在"), received)
        job.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `订阅者还没起来时消息也不会丢`() = runTest {
        val messenger = SnackbarMessenger()
        // 先发，后订阅
        messenger.show("先发的")

        val received = mutableListOf<String>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            messenger.messages.collect { received += it }
        }
        runCurrent()

        assertEquals(listOf("先发的"), received)
        job.cancel()
    }
}
