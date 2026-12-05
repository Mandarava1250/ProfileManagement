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
 * - 字段含 `,` / `"` / 换行（`\n` 或 `\r`）→ 用双引号包起来
 * - 字段内部的 `"` → 转义成 `""`（两个双引号）
 * - 其余情况原样输出（不加引号）
 *
 * ⚠️ 这是 RFC 4180 的**核心规则**，但不是全部：RFC 4180 还要求行分隔符用 CRLF、
 * 文件整体用 CRLF 换行。本项目用的是 `\n`（见 ExportTransactionsUseCase），
 * 绝大多数工具（含 Excel、Numbers、Google Sheets）都能正常读，不为了合规去改。
 *
 * ## Phase 2.8：CSV 公式注入防护
 *
 * 单元格以 `=` / `+` / `-` / `@` 开头时，Excel / Numbers / Google Sheets 会
 * 把它当**公式**执行 —— 这是「CSV 注入」：用户备注里的 `=cmd|'/c calc'!A0`
 * 会在别人打开文件时执行。
 *
 * 防护方式是给这类字段加一个 `'`（单引号）前缀并**强制加双引号**：
 * `"'=1+1"` 在表格里是**文本**，不是公式。
 *
 * ### ⚠️ 负数不能加前缀
 *
 * `-12.34` 也是 `-` 开头，但它在表格里就**是一个数字**，不是公式。
 * 加上 `'` 前缀后导入端 `toDoubleOrNull()` 会解析失败 → 那一行被跳过 →
 * 用户的账少一笔 —— 比公式注入更隐蔽、更糟。
 *
 * 所以必须区分「纯数字」与「不是数字」：
 * - **纯数字**（`-12.34` / `+5` / `-1.5e3`）→ 不加前缀，只加双引号；
 * - **不是数字**但以危险字符开头（`=1+1` / `@SUM(A1)` / `-2+3+cmd|...`）→ 加 `'` 前缀。
 *
 * 判据见 [isPlainNumber]。
 *
 * ### ⚠️ 危险字符前面可能藏着「看不见的引导字符」
 *
 * 只看**原值的第一个字符**是不够的：
 *
 * ```
 * "\t=cmd|'/c calc'!A0"
 * ```
 *
 * 第一个字符是 TAB，不在触发集里 → 不加前缀；又不含 `,` / `"` / 换行 → 不加双引号 → 原样输出。
 * 但 Excel 导入 CSV 时会**先吃掉这个前导 TAB**，落到单元格里就成了 `=cmd|...` → 当公式执行。
 *
 * OWASP 的 CSV 注入清单也明确把 `\t` / `\r` 列进「会被表格软件剥掉的引导字符」。
 *
 * 所以判定顺序是：**先剥掉前导的 TAB / CR / 空格，再看首字符**（见 [FORMULA_LEADING_NOISE]）。
 * 加前缀时 `'` 放在**最前面**（连引导字符一起盖住）——
 * 这样不管表格软件怎么剥前导空白，第一个字符永远不是 `=` / `+` / `-` / `@`。
 */
object CsvEscape {

    /**
     * 会让表格软件把字段当**公式**执行的首字符。
     *
     * `=`（公式）、`+`（公式 / 公式的一部分）、`-`（公式 / 负数）、
     * `@`（Excel 里的 `=@SUM(...)` 写法）。
     */
    private const val FORMULA_TRIGGERS = "=+-@"

    /**
     * 会被表格软件**先剥掉**再判定「是不是公式」的引导字符。
     *
     * OWASP 的 CSV 注入清单把 `\t` / `\r` 也列进危险字符：
     * Excel 导入 CSV 时会先吃掉字段开头的 TAB / CR / 空格，
     * 于是 `"\t=cmd|'/c calc'!A0"` 落到单元格里就成了 `=cmd|...` → 当公式执行。
     *
     * 所以判定「这个字段危险不危险」之前，**必须先剥掉这些引导字符**。
     */
    private const val FORMULA_LEADING_NOISE = "\t\r "

    /** 公式注入防护用的前缀：Excel 把它当「这是文本」的标记 */
    private const val FORMULA_GUARD = "'"

    /**
     * 转义一个 CSV 字段
     *
     * @param value 原始字段值
     * @return 可以直接拼进 CSV 行的字段值
     */
    fun escape(value: String): String {
        // ① 公式注入防护：危险字符开头 + 不是纯数字 → 加 `'` 前缀
        //
        // ⚠️ 判定前必须先剥掉前导的 TAB / CR / 空格（[FORMULA_LEADING_NOISE]）：
        // 表格软件会先吃掉它们，`"\t=1+1"` 到了 Excel 里就是 `=1+1` → 当公式执行。
        val stripped = value.trimStart { it in FORMULA_LEADING_NOISE }
        val triggered = stripped.firstOrNull()?.let { FORMULA_TRIGGERS.contains(it) } == true
        // ⚠️ 「是不是纯数字」也按**剥掉引导字符后**的文本判：
        // `"\t-12.34"` 到了表格里就是 `-12.34`（一个数字，不是公式）→ 不该被加 `'`，
        // 否则导入端 `toDoubleOrNull()` 解析失败 → 那一行被跳过 → 用户的账少一笔。
        val payload = if (triggered && !stripped.isPlainNumber()) FORMULA_GUARD + value else value

        // ② 要不要加双引号？
        //    - 命中危险字符的字段一律加引号 —— 光加 `'` 前缀不够，
        //      没有引号时表格软件仍可能把它当公式。
        //    - 含 `,` / `"` / `\n` / `\r` / `\t` 的字段按 RFC 4180 加引号。
        //      `\r` 也在列：CR 同样是行结束符，字段里出现就必须被引号包住，
        //      否则某些解析器会在这里断行 → 一行变两行。
        //      `\t` 同理：裸 TAB 在字段里会让部分解析器错位。
        val needsQuotes = triggered ||
            payload.contains(",") ||
            payload.contains("\"") ||
            payload.contains("\n") ||
            payload.contains("\r") ||
            payload.contains("\t")

        return if (needsQuotes) "\"" + payload.replace("\"", "\"\"") + "\"" else payload
    }

    /**
     * 把一行字段拼成 CSV 行（各字段之间用逗号分隔）
     *
     * @param values 该行的字段值
     * @return 转义后的 CSV 行（**不含**行尾换行）
     */
    fun joinRow(values: List<String>): String =
        values.joinToString(",") { escape(it) }

    /**
     * 这个字符串是不是一个「普通十进制数字」？
     *
     * 判据刻意收窄：只认 `[-+]?数字[.数字]?[e[+-]数字]?` 这一种形状。
     * 认不出来的一律当**非数字**处理（→ 加 `'` 前缀）——
     * 宁可多一个前缀，也不能让一个真公式混过去。
     *
     * 例：
     * - `-12.34` → 是数字 → 不加前缀
     * - `+5` → 是数字 → 不加前缀
     * - `-1.5e3` → 是数字 → 不加前缀
     * - `-2+3+cmd|'/c calc'!A0` → **不是**数字（`+` 不在指数位置）→ 加前缀
     * - `-` → 不是数字 → 加前缀
     */
    private fun String.isPlainNumber(): Boolean {
        if (isEmpty()) return false
        var i = 0
        if (this[0] == '+' || this[0] == '-') i++
        var digits = 0
        var dots = 0
        while (i < length) {
            val c = this[i]
            when {
                c.isDigit() -> digits++
                c == '.' -> {
                    dots++
                    if (dots > 1) return false
                }
                else -> break
            }
            i++
        }
        if (digits == 0) return false
        if (i == length) return true
        // 走到这里说明尾部还有东西 —— 只允许指数部分
        if (this[i] != 'e' && this[i] != 'E') return false
        i++
        if (i < length && (this[i] == '+' || this[i] == '-')) i++
        var exponentDigits = 0
        while (i < length && this[i].isDigit()) {
            exponentDigits++
            i++
        }
        return exponentDigits > 0 && i == length
    }
}
