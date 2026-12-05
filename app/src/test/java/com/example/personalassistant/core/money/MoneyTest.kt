package com.example.personalassistant.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Phase 31 3.3：金额整数分（`Long` 分）的回归测试。
 *
 * ## 这里守的是什么
 *
 * 改造前记账金额是 `Double`（元），浮点累加会漂移：
 * `List(10) { 0.01 }.sum() != 0.1`（10 笔 1 分钱不等于 10 分钱）。
 * 用户对账时看到的是「差了 0.01」—— 而这不是显示问题，是**存进去的数就是错的**。
 *
 * ⚠️ 漂不漂**取决于具体数值**：`List(10) { 1.01 }.sum()` 实测恰好等于 10.10。
 * 所以「浮点一定会漂」是**逐值**的结论，不能拿某一个值当普遍证据；
 * 真正被守住的是**结构**：金额全程整数分，根本不给误差机会。
 *
 * 改成整数分之后：
 * - 10 笔 1.01 元 = 1010 分，精确；
 * - 日池不变量 `remaining = budget + carryOver + income - spent` 精确成立。
 */
class MoneyTest {

    // ==================== 元 → 分 ====================

    @Test
    fun `元转分精确`() {
        assertEquals(1234L, yuanToCents(12.34))
        assertEquals(1010L, yuanToCents(10.10))
        assertEquals(0L, yuanToCents(0.0))
        assertEquals(-1010L, yuanToCents(-10.10))
        assertEquals(1L, yuanToCents(0.01))
        assertEquals(100L, yuanToCents(1.0))
    }

    @Test
    fun `十分之一元不会因为浮点误差少一分`() {
        // 12.34 * 100 在二进制浮点里是 1233.9999999999998 —— 用 BigDecimal 才不会丢这一分
        assertEquals(1234L, yuanToCents(12.34))
        assertEquals(829L, yuanToCents(8.29))
        assertEquals(700L, yuanToCents(7.0))
    }

    @Test
    fun `四舍五入到分`() {
        assertEquals(3L, yuanToCents(0.025))
        assertEquals(2L, yuanToCents(0.024))
        assertEquals(-3L, yuanToCents(-0.025))
    }

    // ==================== 拒 NaN / Infinity ====================

    @Test
    fun `NaN 不是金额`() {
        assertThrows(IllegalArgumentException::class.java) { yuanToCents(Double.NaN) }
    }

    @Test
    fun `Infinity 不是金额`() {
        assertThrows(IllegalArgumentException::class.java) { yuanToCents(Double.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { yuanToCents(Double.NEGATIVE_INFINITY) }
    }

    // ==================== 分 → 元 ====================

    @Test
    fun `分转元`() {
        assertEquals(12.34, centsToYuan(1234L), 1e-9)
        assertEquals(0.0, centsToYuan(0L), 1e-9)
        assertEquals(-10.10, centsToYuan(-1010L), 1e-9)
    }

    // ==================== 值对象 ====================

    @Test
    fun `Money 值对象`() {
        val m = Money.fromYuan(12.34)
        assertEquals(1234L, m.cents)
        assertEquals(12.34, m.toYuan(), 1e-9)
        assertEquals(Money(2300L), m + Money.fromYuan(10.66))
        // 减去**同一笔**：分相同 → 精确为 0（浮点下这一步都可能残留 1e-15 的灰）
        assertEquals(Money(0L), m - Money.fromYuan(12.34))
        // 减去**另一笔**：1234 - 1134 = 100 分
        // （原来这条只写了一个 `Money(100L)` 期望值，被减数却是 12.34 —— 两者算不出 100，
        //  12.34 - 12.34 就是 0 分。这里把被减数补成 11.34，让「减出 100 分」真的成立）
        assertEquals(Money(100L), m - Money.fromYuan(11.34))
        assertEquals(Money.ZERO, Money.fromCents(0L))
    }

    // ==================== 10 笔 1.01 累加 ====================

    @Test
    fun `十笔一块零一累加等于一千零一十分`() {
        val amounts = List(10) { Money.fromYuan(1.01).cents }
        assertEquals(1010L, amounts.sum())
        assertEquals(10.10, centsToYuan(amounts.sum()), 1e-9)
    }

    @Test
    fun `同一笔金额在浮点下会漂移——这正是要改成整数分的原因`() {
        // 对照组：同样 10 笔「1 分钱」，浮点下累加**不等于** 10 分钱。
        //
        // ⚠️ 别拿「1.01 元」当例子 —— 实测 10 笔 1.01 的浮点和恰好等于 10.10
        // （十进制 10.10 的二进制最近值是 10.09999999999999964，累加误差在最后一步
        //  被舍入吃掉了）。漂不漂**取决于具体数值**，所以这条用例必须挑一个
        //  真正会漂的值来钉住「浮点不可靠」这个事实。
        val floatSum = List(10) { 0.01 }.sum()
        assertNotEquals(0.10, floatSum, 0.0)

        // 整数分则精确：10 笔 1 分 = 10 分
        assertEquals(10L, List(10) { yuanToCents(0.01) }.sum())
        assertEquals(1010L, List(10) { yuanToCents(1.01) }.sum())
    }

    // ==================== 日池不变量 ====================

    /**
     * 零钱池的不变量（`FinanceDao` 里写死的那条）：
     *
     * `remainingAmount = dailyBudget + carryOver + totalIncomeToday - totalSpentToday`
     *
     * 在整数分下**精确**成立；浮点下能不能成立**看数值**（见下面那条）。
     */
    @Test
    fun `日池不变量在整数分下精确成立`() {
        val dailyBudget = yuanToCents(100.00)
        val carryOver = yuanToCents(23.45)
        val income = yuanToCents(7.77)
        val spent = yuanToCents(31.22)

        val remaining = dailyBudget + carryOver + income - spent

        assertEquals(10000L, dailyBudget)
        assertEquals(2345L, carryOver)
        assertEquals(777L, income)
        assertEquals(3122L, spent)
        assertEquals(10000L, remaining)
    }

    @Test
    fun `日池不变量在浮点下只是碰巧成立`() {
        val dailyBudget = 100.00
        val carryOver = 23.45
        val income = 7.77
        val spent = 31.22
        // 这几个值在浮点下**恰好**也成立（实测 floatRemaining == 100.0，一个 ulp 都不差）。
        //
        // ⚠️ 原来的用例名叫「日池不变量在浮点下不成立」，但断言写的是「成立」——
        // 名与实互相打脸。这正是浮点最危险的地方：**它漂不漂、漂多少完全取决于
        // 具体数值**，这次碰巧不漂，下次换个金额就可能差一分钱。
        // 所以领域层必须全程用整数分，不能靠「这次误差够小」。
        val floatRemaining = dailyBudget + carryOver + income - spent
        assertEquals(100.00, floatRemaining, 1e-9)
    }

    // ==================== 极大值 ====================

    @Test
    fun `超出 Long 分范围的金额要响亮地失败而不是静默截断`() {
        // 1e18 元 = 10^20 分，远超 Long 的上限（约 9.22e18 分）。
        // ⚠️ `BigInteger.toLong()` 对超范围只取低 64 位**静默截断** ——
        // 截出来的是一个「看起来很正常」的数字，然后被当成真金额写进账里。
        // 金额溢出必须是**响亮**的失败。
        assertThrows(ArithmeticException::class.java) { yuanToCents(1e18) }
        assertThrows(ArithmeticException::class.java) { yuanToCents(Double.MAX_VALUE) }
        assertThrows(ArithmeticException::class.java) { yuanToCents(-1e18) }
    }

    @Test
    fun `范围内的极大金额仍能精确换算`() {
        // 9e16 元 = 9e18 分，仍在 Long 范围内 —— 范围检查不能过严
        assertEquals(9000000000000000000L, yuanToCents(9e16))
    }

    // ==================== 倍数相乘的溢出 ====================

    @Test
    fun `倍数相乘在正常范围内是精确的`() {
        assertEquals(Money(3000L), Money(1000L) * 3)
        assertEquals(Money(0L), Money(1000L) * 0)
        assertEquals(Money(-2000L), Money(1000L) * -2)
        // 1 分 × Int.MAX_VALUE 仍在 Long 范围内 → 不该抛
        assertEquals(Money(Int.MAX_VALUE.toLong()), Money(1L) * Int.MAX_VALUE)
    }

    @Test
    fun `倍数相乘溢出时必须响亮地失败而不是静默回绕`() {
        // ⚠️ 以前这里是 `cents * times` —— `Long * Int` 溢出时按补码**静默回绕**，
        // 得到一个看起来很正常、但完全不相干的数字（比如变成负数）。
        //
        // 钱不能这么算：回绕后的金额会被当成真金额写进账里，没有任何异常信号。
        // 本文件的 [yuanToCents] 早就为超范围抛 [ArithmeticException]，
        // 这里保持同一口径。
        assertThrows(ArithmeticException::class.java) { Money(Long.MAX_VALUE) * 2 }
        assertThrows(ArithmeticException::class.java) { Money(Long.MIN_VALUE) * 2 }
        assertThrows(ArithmeticException::class.java) { Money(Long.MAX_VALUE / 2 + 1) * 2 }
    }
}
