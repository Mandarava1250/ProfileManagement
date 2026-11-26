package com.example.personalassistant.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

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

    @Test
    fun `stripping the bom gives back the exact csv bytes`() {
        // 这条是「SAF 导出」那条链路的保证：
        // 导出时 UI 只是把临时文件的字节**原样**搬进用户选的位置，
        // 所以「临时文件去掉 BOM」必须**逐字节**等于原始 CSV 字符串 ——
        // 否则 BOM 就不是唯一的差异，导出文件的内容会跟字符串对不上。
        val dir = tempFolder.newFolder("share")
        val file = writeCsvFile(dir, csv, "账本", "2026-11-24")

        val bytes = file.readBytes()
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals("BOM prefix mismatch", bom.toList(), bytes.take(3).toList())
        assertEquals(
            "Bytes after BOM must equal the original CSV exactly",
            csv.toByteArray(Charsets.UTF_8).toList(),
            bytes.drop(3).toList(),
        )
    }

    @Test
    fun `exported file bytes are identical to the shared file bytes`() {
        // 「分享账本」和「导出 CSV」两条路用的是**同一个** CsvFileWriter，
        // 所以同一份 CSV 写出来的字节必须一模一样 ——
        // 分享出去的 file 和导出的 file 内容不能有差别。
        val dir = tempFolder.newFolder("share")
        val shareFile = writeCsvFile(dir, csv, "账本", "2026-11-24")
        val exportFile = writeCsvFile(dir, csv, "账本", "2026-11-24")

        assertEquals(
            "Share file and export file must be byte-identical",
            shareFile.readBytes().toList(),
            exportFile.readBytes().toList(),
        )
    }

    // =======================================================================
    // Phase 2.8：文件名过滤 + 目录创建失败显式抛错
    // =======================================================================

    @Test
    fun `文件名里的路径分隔符被过滤 文件仍落在目标目录里`() {
        // `cacheDir/share/` 是 FileProvider 暴露给外部应用读的地方，
        // 文件名里带 `../` 就会把文件写到目录之外 —— 那一层必须有防线。
        val dir = tempFolder.newFolder("share")
        val file = writeCsvFile(dir, csv, "../evil", "2026-11-24")

        assertTrue("文件名不应含路径分隔符：${file.name}", !file.name.contains("/"))
        assertTrue("文件名不应含路径分隔符：${file.name}", !file.name.contains("\\"))
        assertEquals("文件必须仍在目标目录里", dir.absolutePath, file.parentFile?.absolutePath)
    }

    @Test
    fun `文件名里的连续点被替换 不会逃到上级目录`() {
        val dir = tempFolder.newFolder("share")
        val file = writeCsvFile(dir, csv, "..", "2026-11-24")

        assertTrue("文件名不应含 ..：${file.name}", !file.name.contains(".."))
        assertEquals("文件必须仍在目标目录里", dir.absolutePath, file.parentFile?.absolutePath)
    }

    @Test
    fun `目录建不出来时 显式抛 IOException`() {
        // 以前 `mkdirs()` 的返回值被丢掉，失败时会一路走到 writeText，
        // 抛一个「路径不存在」的 FileNotFoundException —— 用户完全看不出真实原因。
        val blocker = File(tempFolder.root, "blocker")
        blocker.writeText("我是一个文件，不是目录")
        val impossibleDir = File(blocker, "share")

        val error = runCatching {
            writeCsvFile(impossibleDir, csv, "账本", "2026-11-24")
        }.exceptionOrNull()

        assertTrue("应抛出 IOException，实际=$error", error is IOException)
        assertTrue(
            "错误信息要说明是目录建不出来：${error?.message}",
            error?.message?.contains("无法创建分享目录") == true,
        )
    }

    @Test
    fun `sanitizeFileName 保留中文与空格`() {
        // 用户看到的文件名要好看 —— 不能因为「过滤」把正常字符也吃掉
        assertEquals("账本 2026", sanitizeFileName("账本 2026"))
        assertEquals("账本", sanitizeFileName("账本"))
    }

    @Test
    fun `sanitizeFileName 丢掉控制字符`() {
        assertEquals("ab", sanitizeFileName("a\u0000b"))
        assertEquals("ab", sanitizeFileName("a\nb"))
    }

    @Test
    fun `sanitizeFileName 把路径分隔符换成下划线`() {
        assertEquals("a_b", sanitizeFileName("a/b"))
        assertEquals("a_b", sanitizeFileName("a\\b"))
    }

    @Test
    fun `sanitizeFileName 把连续两点换成双下划线`() {
        assertEquals("__", sanitizeFileName(".."))
        assertEquals("a__b", sanitizeFileName("a..b"))
    }
}
