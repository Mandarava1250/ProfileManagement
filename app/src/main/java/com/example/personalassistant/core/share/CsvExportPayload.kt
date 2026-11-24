package com.example.personalassistant.core.share

import java.io.File

/**
 * Phase 30 P8：待导出的 CSV 文件（VM → UI 的一次性交接）
 *
 * ## 它装的是什么
 *
 * - [file]：**已经写好、已经带 BOM** 的临时文件（`cacheDir/share/` 下，
 *   由 [CsvFileWriter] 产出）。
 * - [rowCount]：数据行数（不含表头）—— 只用来拼「已导出 N 行」那句反馈。
 *
 * ## 为什么 UI 侧拿到的是「文件」而不是「CSV 字符串」
 *
 * 因为**BOM 只能在写文件那一步加**（见 [CsvFileWriter]）。
 * 如果让 UI 拿字符串自己拼 BOM，就出现了**两套加 BOM 的地方**，
 * 迟早有一处漏掉 —— 而漏掉的症状是「Excel 打开中文乱码」，不报错，很难查。
 *
 * 所以这里传**文件**：UI 只需要把字节原样搬进 SAF 选定的位置，
 * BOM 自然跟着走，UI 一行 BOM 逻辑都没有。
 *
 * ## 为什么还要带 rowCount
 *
 * 文件里只有字节，行数得单独带 —— 总不能为了显示一句反馈
 * 把整个文件再读回来数行吧。
 *
 * @param file 已带 BOM 的临时 CSV 文件
 * @param rowCount 数据行数（不含表头）
 */
data class CsvExportPayload(
    val file: File,
    val rowCount: Int,
) {
    /** 给 SAF 选位置时的建议文件名（就是临时文件的名字） */
    val suggestedName: String get() = file.name
}
