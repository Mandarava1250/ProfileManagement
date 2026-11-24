package com.example.personalassistant.core.share

/**
 * Phase 30 P8：CSV 字段转义（RFC 4180 风格）
 *
 * ## 为什么要单独抽出来
 *
 * 原来转义逻辑是 [com.example.personalassistant.feature.finance.domain.usecase.ExportTransactionsUseCase]
 * 里的一个 private 方法。现在「导出 CSV」和「分享 CSV 文件」两条路都要用它，
 * 各自写一份的话，早晚有一处改了另一处没改 —— 转义规则漂移是最难查的一类 bug
 * （表现为「Excel 打开多出一列」，而不是报错的）。
 *
 * 故抽到 `core/share` —— 它**不认识任何领域模型**，只认字符串。
 *
 * ## 转义规则
 *
 * - 字段含 `,` / `"` / 换行 → 用双引号包起来
 * - 字段内部的 `"` → 转义成 `""`（两个双引号）
 * - 其余情况原样输出（不加引号）
 *
 * ⚠️ 这是 RFC 4180 的**核心规则**，但不是全部：RFC 4180 还要求行分隔符用 CRLF、
 * 文件整体用 CRLF 换行。本项目用的是 `\n`（见 ExportTransactionsUseCase），
 * 绝大多数工具（含 Excel、Numbers、Google Sheets）都能正常读，不为了合规去改。
 */
object CsvEscape {

    /**
     * 转义一个 CSV 字段
     *
     * @param value 原始字段值
     * @return 可以直接拼进 CSV 行的字段值
     */
    fun escape(value: String): String {
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\""
        }
        return value
    }

    /**
     * 把一行字段拼成 CSV 行（各字段之间用逗号分隔）
     *
     * @param values 该行的字段值
     * @return 转义后的 CSV 行（**不含**行尾换行）
     */
    fun joinRow(values: List<String>): String =
        values.joinToString(",") { escape(it) }
}
