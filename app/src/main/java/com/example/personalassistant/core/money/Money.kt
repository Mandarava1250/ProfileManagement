package com.example.personalassistant.core.money

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * 金额值对象：**以「分」为单位的 `Long`**（Phase 31 3.3）。
 *
 * ## 为什么要有它
 *
 * 改造前记账金额全部是 `Double`（单位：元）。`Double` 是二进制浮点，
 * 十进制小数无法精确表示，于是：
 *
 * ```kotlin
 * 0.1 + 0.2                 // 0.30000000000000004
 * List(10) { 0.01 }.sum()   // != 0.1 —— 10 笔 1 分钱不等于 10 分钱
 * ```
 *
 * 「记了 10 笔 1 分，合计却不是 10 分」——用户对账时看到的就是「差了 0.01」。
 * 而「余额不足 0.01 元也扣不动」这类边界，浮点比较更是随累加顺序漂移。
 *
 * ⚠️ 漂不漂**取决于具体数值**：`List(10) { 1.01 }.sum()` 实测恰好等于 10.10
 * （十进制 10.10 的二进制最近值是 10.09999999999999964，累加误差在最后一步
 * 被舍入吃掉了）。所以「改成整数分」不能靠「挑一个会漂的值来证明」——
 * 必须靠**结构**保证：金额全程整数，压根不给误差机会。
 *
 * 根治办法只有一个：**金额全程用整数「分」**，只在**边界**（UI 输入 / UI 展示 / CSV 文本）
 * 转成元。领域层内部全程 `Long` 加减 → 结果**精确、可复现**。
 *
 * ## 为什么是值对象而不是裸 `Long`
 *
 * 裸 `Long` 分**没有单位**：`totalAmount = 3000` 是 3000 分还是 3000 元？
 * 传错单位编译器不报错，运行时金额差 100 倍 —— 那是比浮点误差更难发现的 bug。
 * [Money] 把「分」这个单位写进类型里，函数签名自带单位语义。
 *
 * ## 用法
 *
 * 领域模型的金额字段统一是裸 `Long`（分），因为它们要直接映射到 Room 的 `INTEGER` 列；
 * 需要做单位转换时用本类的顶层函数：
 *
 * ```kotlin
 * val cents: Long = yuanToCents(12.34)   // 1234
 * val yuan: Double = centsToYuan(1234)   // 12.34
 * ```
 *
 * ## ⚠️ 舍入规则：四舍五入（HALF_UP），且**拒绝 NaN / Infinity**
 *
 * - 用 [BigDecimal] 而不是 `x * 100`：`12.34 * 100` 在二进制浮点里是
 *   `1233.9999999999998`，先乘再舍会得到 1234 但过程脆弱；
 *   `BigDecimal.valueOf(12.34)` 走的是 `Double.toString()`，即「用户写的那个十进制 12.34」。
 * - HALF_UP（.5 进位）而不是 HALF_EVEN：钱按「四舍五入」是用户的直觉，
 *   银行家舍入会让「0.005 → 0.00、0.015 → 0.02」这种反直觉结果出现在账上。
 * - NaN / Infinity 必须拒：它们是 `Double` 的合法取值，
 *   `BigDecimal.valueOf(Double.NaN)` 直接抛 `NumberFormatException`，
 *   `BigDecimal.valueOf(Double.POSITIVE_INFINITY)` 也一样 —— 与
 *   [com.example.personalassistant.core.utils.AmountParser] 的守卫规则一致
 *   （Phase 31 2.1 建立的「金额输入守卫」）。
 */
@JvmInline
value class Money(val cents: Long) : Comparable<Money> {

    /** 转成「元」（`Double`）。只在 UI 展示 / 文本导出边界用。 */
    fun toYuan(): Double = cents / 100.0

    operator fun plus(other: Money): Money = Money(cents + other.cents)

    operator fun minus(other: Money): Money = Money(cents - other.cents)

    /**
     * 倍数相乘（单位仍是「分」）。
     *
     * ## ⚠️ 为什么用 [Math.multiplyExact] 而不是 `cents * times`
     *
     * `Long * Int` 在 Kotlin 里会**静默溢出**：溢出时按补码回绕，
     * 得到一个看起来很正常、但完全不相干的数字。
     *
     * 钱不能这么算：一笔 9,000,000,000,000,000 分（约 90 亿亿元）的金额乘 3，
     * 回绕后可能变成一笔**负数**或**小数**的金额 ——
     * 而且它看起来就是「一个正常的 Long」，没有任何异常信号。
     *
     * 本文件里 [yuanToCents] 早就为超范围做了**响亮的失败**（抛
     * [ArithmeticException]），这里保持同一口径：
     * 溢出就是 [ArithmeticException]，不装作没事。
     *
     * @throws ArithmeticException 结果超出 `Long` 能表示的范围
     */
    operator fun times(times: Int): Money =
        Money(Math.multiplyExact(cents, times.toLong()))

    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

    override fun toString(): String = "$cents 分"

    companion object {
        /** 零 */
        val ZERO: Money = Money(0L)

        /** 直接用「分」构造。 */
        fun fromCents(cents: Long): Money = Money(cents)

        /**
         * 由「元」构造（**四舍五入到分**，拒绝 NaN / Infinity）。
         *
         * @throws IllegalArgumentException 入参不是有限数（NaN / Infinity）
         */
        fun fromYuan(yuan: Double): Money = Money(yuanToCents(yuan))
    }
}

/** `Long` 能表示的分值上界（用于换算后的范围检查）。 */
private val LONG_MAX_CENTS: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)

/** `Long` 能表示的分值下界（用于换算后的范围检查）。 */
private val LONG_MIN_CENTS: BigInteger = BigInteger.valueOf(Long.MIN_VALUE)

/**
 * 「元」→ 「分」（四舍五入到分）。
 *
 * @throws IllegalArgumentException 入参不是有限数（NaN / Infinity）
 * @throws ArithmeticException 换算出的分值超出 `Long` 能表示的范围
 */
fun yuanToCents(yuan: Double): Long {
    require(yuan.isFinite()) {
        "金额必须是有限数（NaN / Infinity 不合法）：$yuan"
    }
    val cents = BigDecimal.valueOf(yuan)
        .movePointRight(2)
        .setScale(0, RoundingMode.HALF_UP)
        .toBigInteger()
    // ⚠️ `toLongExact()` 是 Java 9 才有的 API，Android 的 java.math.BigDecimal 没有
    // （desugaring 也不覆盖它）→ 只能退到 Java 1.2 就有的 `toBigInteger().toLong()`。
    //
    // 但**两者行为并不一致**：`toLongExact()` 超范围抛 ArithmeticException，
    // 而 `BigInteger.toLong()` 只取低 64 位**静默截断** ——
    // 1e18 元（= 10^20 分）会被截成一个完全不相干的数字，
    // 然后当成一笔「看起来很正常」的金额写进账里，谁都发现不了。
    //
    // 金额溢出必须是**响亮**的失败，所以这里自己补上范围检查，
    // 把 `toLongExact()` 原本的语义补回来（异常类型也保持 ArithmeticException）。
    if (cents > LONG_MAX_CENTS || cents < LONG_MIN_CENTS) {
        throw ArithmeticException("金额超出可表示范围（分）：$yuan 元")
    }
    return cents.toLong()
}

/**
 * 「分」→ 「元」（`Double`）。
 *
 * 只在 UI 展示 / 文本导出边界用；领域层内部一律用整数分。
 */
fun centsToYuan(cents: Long): Double = cents / 100.0
