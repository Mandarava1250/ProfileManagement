package com.example.personalassistant.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 30 P8：CSV 转义单元测试
 *
 * 这份逻辑原先是 [com.example.personalassistant.feature.finance.domain.usecase.ExportTransactionsUseCase]
 * 里的 private 方法，P8 把它抽到 `core/share` 供「导出」与「分享」共用。
 * 抽出来就得盯住 —— 转义漂移表现为「Excel 打开多出一列」，不会报错，很难查。
 */
class CsvEscapeTest {

    @Test
    fun `plain value stays unchanged`() {
        assertEquals("午餐", CsvEscape.escape("午餐"))
        assertEquals("25.5", CsvEscape.escape("25.5"))
    }

    @Test
    fun `value with comma gets quoted`() {
        assertEquals("\"foo,bar\"", CsvEscape.escape("foo,bar"))
    }

    @Test
    fun `value with quote gets quoted and doubled`() {
        assertEquals("\"say \"\"hi\"\"\"", CsvEscape.escape("say \"hi\""))
    }

    @Test
    fun `value with newline gets quoted`() {
        assertEquals("\"line1\nline2\"", CsvEscape.escape("line1\nline2"))
    }

    @Test
    fun `join row escapes each field`() {
        val row = CsvEscape.joinRow(listOf("a", "b,c", "d\"e"))
        assertEquals("a,\"b,c\",\"d\"\"e\"", row)
    }

    @Test
    fun `join row with single field needs no separator`() {
        assertEquals("only", CsvEscape.joinRow(listOf("only")))
    }

    // =======================================================================
    // Phase 2.8：CSV 公式注入防护
    //
    // 单元格以 `=` / `+` / `-` / `@` 开头时，Excel / Numbers / Google Sheets
    // 会把它当**公式**执行（CSV 注入）。防护 = 加 `'` 前缀 + 强制加双引号。
    // =======================================================================

    @Test
    fun `以等号开头的字段 加前缀并加双引号`() {
        // 典型的注入载荷：打开文件的人会执行这条命令
        assertEquals("\"'=1+1\"", CsvEscape.escape("=1+1"))
        assertEquals("\"'=cmd|'/c calc'!A0\"", CsvEscape.escape("=cmd|'/c calc'!A0"))
    }

    @Test
    fun `以 at 号开头的字段 加前缀并加双引号`() {
        assertEquals("\"'@SUM(A1)\"", CsvEscape.escape("@SUM(A1)"))
    }

    @Test
    fun `以加号开头但不是纯数字的字段 加前缀`() {
        assertEquals("\"'+cmd|'/c calc'!A0\"", CsvEscape.escape("+cmd|'/c calc'!A0"))
    }

    @Test
    fun `以减号开头但不是纯数字的字段 加前缀`() {
        // 这是真实存在的绕过手法：`-2+3+cmd|...` 开头是 `-`，但整体不是数字
        assertEquals("\"'-2+3+cmd|'/c calc'!A0\"", CsvEscape.escape("-2+3+cmd|'/c calc'!A0"))
    }

    @Test
    fun `负数金额 不加前缀 只加双引号`() {
        // ⚠️ 这条是导入端的生命线：加了 `'` 前缀，`toDoubleOrNull()` 会解析失败，
        // 那一行会被导入端跳过 → 用户的账少一笔。所以负数**不能**加前缀。
        assertEquals("\"-12.34\"", CsvEscape.escape("-12.34"))
        assertEquals("\"+5\"", CsvEscape.escape("+5"))
        assertEquals("\"-1.5e3\"", CsvEscape.escape("-1.5e3"))
    }

    @Test
    fun `负数金额 去掉引号后仍能被导入端解析成数字`() {
        // 直接模拟导入端的口径：去引号 → toDoubleOrNull()
        val escaped = CsvEscape.escape("-12.34")
        val unquoted = escaped.removeSurrounding("\"")
        assertEquals(-12.34, unquoted.toDoubleOrNull()!!, 0.0001)
    }

    @Test
    fun `普通负数不被当成公式 但仍被引号包住`() {
        // 断言「纯数字」与「危险前缀」是两件事：
        // 负数命中危险前缀 → 加引号；负数不是公式 → 不加 `'` 前缀。
        val escaped = CsvEscape.escape("-12.34")
        assertTrue("负数不应带 ' 前缀：$escaped", !escaped.contains("'"))
        assertTrue("负数应被引号包住：$escaped", escaped.startsWith("\"") && escaped.endsWith("\""))
    }

    @Test
    fun `不是数字的减号开头字段 带前缀后导入端解析不出数字`() {
        // 反向确认：加前缀确实改变了内容（= 注入载荷被中和了）
        val escaped = CsvEscape.escape("-2+3")
        assertTrue("应带 ' 前缀：$escaped", escaped.contains("'-2+3"))
    }

    // =======================================================================
    // Phase 2.8：裸 \r（CR-only）也必须被引号包住
    // =======================================================================

    @Test
    fun `裸 CR 的字段 被加双引号`() {
        // CR 也是行结束符。字段里出现 CR 却不被引号包住，
        // 某些解析器会在这里断行 → 一行变两行 → 整张表错位。
        assertEquals("\"a\rb\"", CsvEscape.escape("a\rb"))
    }

    @Test
    fun `CRLF 的字段 被加双引号`() {
        assertEquals("\"a\r\nb\"", CsvEscape.escape("a\r\nb"))
    }

    @Test
    fun `裸 CR 不再原样输出`() {
        val escaped = CsvEscape.escape("a\rb")
        assertTrue("CR 必须在引号内：$escaped", escaped.startsWith("\"") && escaped.endsWith("\""))
    }
}
