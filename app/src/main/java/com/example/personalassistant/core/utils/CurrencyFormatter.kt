package com.example.personalassistant.core.utils

import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import java.text.DecimalFormat
import java.util.Locale

/**
 * 货币格式化工具
 */
object CurrencyFormatter {

    private val FORMATTER = DecimalFormat("#,##0.00")
    private val FORMATTER_NO_DECIMAL = DecimalFormat("#,##0")

    /** 默认货币符号 */
    const val DEFAULT_SYMBOL = "¥"

    /**
     * 格式化金额：保留两位小数，加千分位
     * 例：1234.5 -> "¥1,234.50"
     */
    fun format(
        amount: Double,
        symbol: String = DEFAULT_SYMBOL,
        showSymbol: Boolean = true
    ): String {
        val prefix = if (showSymbol) symbol else ""
        return "$prefix${FORMATTER.format(amount)}"
    }

    /**
     * 格式化金额（**单位：分**）—— Phase 31 3.3。
     *
     * 领域层内部一律用整数「分」，只有展示时才转回「元」，所以格式化器需要一个
     * 直接吃分的入口：先把分拆成「整数元 + 小数分」再拼字符串，
     * **不经过 `cents / 100.0` 的浮点除法** —— 那样会重新引入二进制表示误差
     * （例如 829 分 → 8.29 在某些边界上会变成 8.289999999999999）。
     *
     * 例：1234 -> "¥12.34"；-1234 -> "-¥12.34"；123400 -> "¥1,234"
     */
    fun formatCents(
        cents: Long,
        symbol: String = DEFAULT_SYMBOL,
        showSymbol: Boolean = true
    ): String {
        val prefix = if (showSymbol) symbol else ""
        val negative = cents < 0
        val abs = if (negative) -cents else cents
        val yuan = abs / 100
        val fraction = abs % 100
        val grouped = String.format(Locale.US, "%,d", yuan)
        val body = if (fraction == 0L) {
            grouped
        } else {
            "$grouped.${fraction.toString().padStart(2, '0')}"
        }
        return if (negative) "-$prefix$body" else "$prefix$body"
    }

    /** 格式化金额（不含小数）："¥1,234" */
    fun formatCompact(amount: Double, symbol: String = DEFAULT_SYMBOL): String =
        "$symbol${FORMATTER_NO_DECIMAL.format(amount)}"

    /**
     * 解析用户输入的金额字符串为 Double
     * 支持：
     * - "¥12.34" / "￥12.34" / "$12.34"
     * - "1,234.56"
     * - "12.34" / "12"
     * 返回 null 表示格式错误
     *
     * ## 为什么交给 [AmountParser]
     *
     * 原来的 `takeIf { it >= 0 }` 挡不住 `Infinity` ——
     * Kotlin 的 `toDoubleOrNull()` 接受 `"Infinity"` 并返回 `Infinity`（不是 null），
     * 而 `Infinity >= 0` 成立 → 一个无限大的金额能一路落库。
     * [AmountParser] 统一挡掉 NaN / Infinity / 超上限 / 负数。
     */
    fun parse(text: String): Long? {
        val yuan = parseYuan(text) ?: return null
        return yuanToCents(yuan)
    }

    /**
     * 解析用户输入的金额字符串为「元」（`Double`）。
     *
     * 保留这个入口是为了 UI 层的「先按元展示、再按分存库」两步走法；
     * 真正写库时必须用 [parse]（分）。
     */
    fun parseYuan(text: String): Double? {
        if (text.isBlank()) return null
        val cleaned = text.trim()
            .replace("¥", "")
            .replace("￥", "")
            .replace("$", "")
            .replace(",", "")
        return AmountParser.parse(cleaned)
    }

    /** 带符号的快捷格式化 */
    fun formatYuan(amount: Double): String = format(amount, "¥")

    /** 带正负号的格式化（用于显示盈亏） */
    fun formatSigned(amount: Double, symbol: String = DEFAULT_SYMBOL): String {
        val sign = if (amount >= 0) "+" else "-"
        return "$sign$symbol${FORMATTER.format(kotlin.math.abs(amount))}"
    }
}
