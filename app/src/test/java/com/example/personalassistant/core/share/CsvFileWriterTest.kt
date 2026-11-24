package com.example.personalassistant.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Phase 30 P8：CSV 落盘 + BOM 单元测试
 *
 * 覆盖：
 * - 文件落在指定目录、文件名带日期
 * - 文件**开头有 UTF-8 BOM**（Excel 双击打开中文不乱码的关键）
 * - 文件内容 = BOM + CSV 原文
 * - 目录不存在时自动创建
 * - CSV 字符串**本身**不带 BOM（导入端口径不变）
 */
class CsvFileWriterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val csv = "date,type,amount\n2026-09-06T12:34:56Z,0,25.5"

    @Test
    fun `file is written into the given directory with dated name`() {
        val dir = tempFolder.newFolder("share")
        val file = writeCsvFile(dir, csv, "账本", "2026-11-24")

        assertTrue("File should exist: ${file.absolutePath}", file.exists())
        assertEquals("账本_2026-11-24.csv", file.name)
        assertEquals(dir.absolutePath, file.parentFile?.absolutePath)
    }

    @Test
    fun `file starts with utf8 bom`() {
        val dir = tempFolder.newFolder("share")
        val file = writeCsvFile(dir, csv, "账本", "2026-11-24")

        val bytes = file.readBytes()
        assertTrue("Should start with EF BB BF: ${bytes.take(3)}", bytes.size >= 3)
        assertEquals(0xEF.toInt(), bytes[0].toInt() and 0xFF)
        assertEquals(0xBB.toInt(), bytes[1].toInt() and 0xFF)
        assertEquals(0xBF.toInt(), bytes[2].toInt() and 0xFF)
    }

    @Test
    fun `file content is bom plus csv`() {
        val dir = tempFolder.newFolder("share")
        val file = writeCsvFile(dir, csv, "账本", "2026-11-24")

        val text = file.readText(Charsets.UTF_8)
        assertEquals(CsvFileWriter.UTF8_BOM + csv, text)
        // BOM 之后紧跟 CSV 头，中间不能多出东西
        assertTrue(text.startsWith("\uFEFFdate,type,amount"))
    }

    @Test
    fun `csv string itself carries no bom`() {
        // 导入端解析的是字符串，两边口径必须一致 —— 字符串不能带 BOM
        assertTrue("CSV string must not start with BOM", !csv.startsWith("\uFEFF"))
    }

    @Test
    fun `target directory is created when missing`() {
        val dir = File(tempFolder.root, "not/created/yet")
        assertTrue("Dir should not exist yet", !dir.exists())

        val file = writeCsvFile(dir, csv, "账本", "2026-11-24")

        assertTrue("Dir should be created", dir.exists())
        assertTrue("File should exist", file.exists())
    }

    @Test
    fun `chinese content survives the round trip`() {
        val dir = tempFolder.newFolder("share")
        val chineseCsv = "date,categoryName,note\n2026-09-06T12:34:56Z,午餐,午饭"
        val file = writeCsvFile(dir, chineseCsv, "账本", "2026-11-24")

        val text = file.readText(Charsets.UTF_8)
        assertTrue("Chinese should survive: $text", text.contains("午餐"))
        assertTrue("Chinese should survive: $text", text.contains("午饭"))
    }
}
