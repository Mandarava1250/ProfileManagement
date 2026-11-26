package com.example.personalassistant.core.utils

/**
 * 金额输入的**统一解析与守卫**（纯函数，无 IO、无 Android 依赖）
 *
 * ## 为什么需要它
 *
 * 改造前，记账相关的金额解析散落在各处，各写各的：
 *
 * ```kotlin
 * amountText.toDoubleOrNull() ?: 0.0          // AddTransactionViewModel —— 静默归 0
 * amount.toDoubleOrNull() ?: 0.0              // RecurringExpenseSheet   —— 静默归 0
 * trimmed.toDoubleOrNull() ?: return "..."    // BudgetViewModel         —— 有文案，但漏判 Infinity
 * ```
 *
 * 三个问题：
 *
 * 1. **静默归 0**：用户输入 `"abc"`（或中文输入法候选词），金额悄悄变成 0 元，
 *    界面上显示「0.00」——用户以为存了 0 元的记录，其实他刚才输错了。
 * 2. **`Infinity` 漏网**：Kotlin 的 `toDoubleOrNull()` **接受** `"Infinity"` /
 *    `"NaN"` 并返回对应的浮点值（底层是 `Double.parseDouble`），而不是返回 null。
 *    `takeIf { it > 0.0 }` 对 `Infinity` 成立 → 一个无限大的金额能一路落库。
 * 3. **没有上限**：手滑输一个 `1e308`，落库后所有 SUM 聚合都会溢出。
 *
 * 现在统一走这里：**解析不出来就返回 null，让调用方给可见的错误文案**，
 * 绝不静默变成 0。
 */
object AmountParser {

    /**
     * 单笔金额上限。
     *
     * 约一亿元 —— 超过这个数基本可以断定是手滑或粘贴错了，
     * 而它一旦落库，`SUM(amount)` 之类的聚合就会把整页数字带偏。
     */
    const val MAX_AMOUNT = 99_999_999.99

    /**
     * 解析用户输入的金额。
     *
     * 判定顺序：
     * 1. 空串 → null（用户正在清空输入框）
     * 2. 解析失败 → null
     * 3. `!isFinite()` → null（**挡掉 NaN 与 Infinity**）
     * 4. 超过 [MAX_AMOUNT] → null
     * 5. 负数且不允许负数 → null
     *
     * @param text 用户输入的原始文本
     * @param allowNegative 是否允许负数（转账/冲正等场景可能需要）
     * @return 合法金额；不合法时返回 null
     */
    fun parse(text: String, allowNegative: Boolean = false): Double? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val value = trimmed.toDoubleOrNull() ?: return null
        if (!value.isFinite()) return null
        if (value > MAX_AMOUNT) return null
        if (!allowNegative && value < 0.0) return null
        return value
    }

    /**
     * 解析并给出**可直接展示**的错误文案。
     *
     * 与 [parse] 的判定完全一致，只是把「为什么不合法」讲清楚给用户看。
     */
    fun parseWithMessage(text: String, allowNegative: Boolean = false): AmountParseResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return AmountParseResult.Invalid("请输入金额")
        val value = trimmed.toDoubleOrNull()
            ?: return AmountParseResult.Invalid("「$trimmed」不是有效金额")
        if (!value.isFinite()) {
            return AmountParseResult.Invalid("「$trimmed」不是有效金额")
        }
        if (value > MAX_AMOUNT) {
            return AmountParseResult.Invalid("金额不能超过 ${MAX_AMOUNT.toLong()} 元")
        }
        if (!allowNegative && value < 0.0) {
            return AmountParseResult.Invalid("金额不能是负数")
        }
        return AmountParseResult.Ok(value)
    }
}

/**
 * 金额解析的结果。
 */
sealed interface AmountParseResult {

    /** 解析成功。 */
    data class Ok(val value: Double) : AmountParseResult

    /** 解析失败，[message] 是给用户看的文案。 */
    data class Invalid(val message: String) : AmountParseResult
}
