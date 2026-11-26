package com.example.personalassistant.feature.finance.presentation.util

import java.text.NumberFormat
import java.util.Locale

/**
 * Phase 7a：金额格式化
 *
 * - 默认中文 locale：保留 2 位小数 + 千分位逗号（"¥1,234.56"）
 * - 负数红色显示（Composed 调用方处理颜色）
 */
object MoneyFormat {

    /**
     * 每次新建一个 [NumberFormat]，**不共享实例**。
     *
     * [NumberFormat] 内部有可变的解析状态（`DecimalFormat` 的分组分隔符、
     * 负号前缀、上一轮的分组位置缓存），**不是线程安全的**。
     * 而 [format] 会被多个 Composable 在不同线程上并发调用 —— 共用一个实例时，
     * 一个线程正在写分隔符，另一个线程正在读，就会偶发串格式
     * （"1,234.56" 变成 "1,234.567" 或丢掉千分位）。
     *
     * 复现概率低（要两个线程恰好同时进 `format`），但一旦出现就是
     * 「金额显示错了」——用户会当成真账目，所以宁可多花一次
     * `getNumberInstance` 的开销。
     */
    private fun newFormat(): NumberFormat = NumberFormat.getNumberInstance(Locale.CHINA).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }

    /**
     * 格式化金额，带 ¥ 符号。
     * - 正数 → "¥1,234.56"
     * - 负数 → "¥-1,234.56"
     * - 0 → "¥0.00"
     */
    fun format(amount: Double): String {
        return "¥" + newFormat().format(amount)
    }

    /** 仅数字，不带符号（用于编辑框） */
    fun formatPlain(amount: Double): String = newFormat().format(amount)

    /**
     * 格式化百分比（0..1 → "12%"）
     * - ratio=0.1234 → "12%"
     * - ratio=1.5 → "150%"（超支）
     */
    fun formatPercent(ratio: Double): String {
        return "${(ratio * 100).toInt()}%"
    }
}
