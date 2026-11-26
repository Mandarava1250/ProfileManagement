package com.example.personalassistant.core.backup.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Phase 2.8：[BackupLimits] 的单元测试。
 *
 * ## 这里最要紧的一条
 *
 * **上限之间必须自洽** —— 「导出能产出的东西，导入必须能读回去」。
 *
 * 这条不变量以前没人守：改一个上限就可能造出「导得出来、导不回去」的备份，
 * 而且症状是**静默**的（用户导出了、拿去恢复、恢复失败，报「文件损坏」）。
 * 所以这里用断言把它钉死 —— 谁想调上限，先看这里。
 */
class BackupLimitsTest {

    // =======================================================================
    // 1) 上限之间的自洽性
    // =======================================================================

    @Test
    fun `导出产出的备份一定能被导入侧读回去`() {
        // ① 导出未压缩总量 ≤ 导入未压缩总量上限
        assertTrue(
            "导出未压缩总量必须 ≤ 导入未压缩总量上限",
            BackupLimits.MAX_EXPORT_UNCOMPRESSED_BYTES <= BackupLimits.MAX_TOTAL_UNCOMPRESSED_BYTES,
        )
        // ② 导出未压缩总量 ≤ 导入文件本体上限
        //    （压缩后体积不会更大；加密容器只多 45 字节头部）
        assertTrue(
            "导出未压缩总量必须 ≤ 导入文件本体上限（否则导出的备份自己导不回来）",
            BackupLimits.MAX_EXPORT_UNCOMPRESSED_BYTES < BackupLimits.MAX_FILE_BYTES,
        )
        // ③ 单条目上限 ≤ 未压缩总量上限
        assertTrue(
            "单条目上限必须 ≤ 未压缩总量上限",
            BackupLimits.MAX_ENTRY_BYTES <= BackupLimits.MAX_TOTAL_UNCOMPRESSED_BYTES,
        )
        // ④ files 区段总量 ≤ 导出未压缩总量
        assertTrue(
            "files 区段总量必须 ≤ 导出未压缩总量",
            BackupLimits.MAX_FILES_SECTION_BYTES <= BackupLimits.MAX_EXPORT_UNCOMPRESSED_BYTES,
        )
        // ⑤ 单附件上限 ≤ files 区段总量
        assertTrue(
            "单附件上限必须 ≤ files 区段总量",
            BackupLimits.MAX_ATTACHMENT_BYTES <= BackupLimits.MAX_FILES_SECTION_BYTES,
        )
    }

    @Test
    fun `上限都是正数`() {
        assertTrue(BackupLimits.MAX_FILE_BYTES > 0)
        assertTrue(BackupLimits.MAX_ENTRY_BYTES > 0)
        assertTrue(BackupLimits.MAX_TOTAL_UNCOMPRESSED_BYTES > 0)
        assertTrue(BackupLimits.MAX_ATTACHMENT_BYTES > 0)
        assertTrue(BackupLimits.MAX_FILES_SECTION_BYTES > 0)
        assertTrue(BackupLimits.MAX_EXPORT_UNCOMPRESSED_BYTES > 0)
    }

    // =======================================================================
    // 2) readAtMost：限量读
    // =======================================================================

    @Test
    fun `readAtMost 读不满上限时 正常返回`() {
        val bytes = BackupLimits.readAtMost(ByteArrayInputStream(ByteArray(100)), limit = 1000)
        assertEquals(100, bytes.size)
    }

    @Test
    fun `readAtMost 刚好等于上限时 正常返回`() {
        val bytes = BackupLimits.readAtMost(ByteArrayInputStream(ByteArray(100)), limit = 100)
        assertEquals(100, bytes.size)
    }

    @Test
    fun `readAtMost 超过上限时 抛 BackupTooLargeException`() {
        // 这是防 zip bomb 的第一道闸：宁可在这里失败，也不能让整个条目进内存。
        val error = runCatching {
            BackupLimits.readAtMost(ByteArrayInputStream(ByteArray(100)), limit = 99)
        }.exceptionOrNull()

        assertTrue("应抛 BackupTooLargeException，实际=$error", error is BackupTooLargeException)
    }

    @Test
    fun `readAtMost 空流返回空数组`() {
        val bytes = BackupLimits.readAtMost(ByteArrayInputStream(ByteArray(0)), limit = 100)
        assertEquals(0, bytes.size)
    }

    @Test
    fun `readAtMost 读到的内容与原流一致`() {
        val original = ByteArray(64) { it.toByte() }
        val bytes = BackupLimits.readAtMost(ByteArrayInputStream(original), limit = 1024)
        assertEquals(original.toList(), bytes.toList())
    }

    // =======================================================================
    // 3) 错误文案
    // =======================================================================

    @Test
    fun `describeBytes 输出人类看得懂的尺寸`() {
        assertEquals("1 MB", BackupLimits.describeBytes(1024L * 1024))
        assertEquals("48 MB", BackupLimits.describeBytes(48L * 1024 * 1024))
    }
}
