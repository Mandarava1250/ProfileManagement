package com.example.personalassistant.core.share

import org.junit.Assert.assertEquals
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
}
