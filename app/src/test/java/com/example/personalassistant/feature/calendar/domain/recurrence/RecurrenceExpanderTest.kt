package com.example.personalassistant.feature.calendar.domain.recurrence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 8 Sub-step 9 Step 3：RecurrenceExpander 单元测试
 *
 * 覆盖：
 * - DAILY 步进
 * - WEEKLY × BYDAY（核心场景）
 * - MONTHLY × BYMONTHDAY（含负数 = 月末）
 * - YEARLY × BYMONTH + BYDAY + BYSETPOS
 * - COUNT / UNTIL 截断
 * - first occurrence 命中规则
 * - EventOccurrence 标记
 */
class RecurrenceExpanderTest {

    // ===== DAILY =====

    @Test
    fun `daily every day`() {
        val rule = RecurrenceRule.daily()
        val start = LocalDate.of(2026, 9, 1)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 9, 7))
        // 9/1..9/7 共 7 天
        assertEquals(7, result.size)
        assertEquals(LocalDate.of(2026, 9, 1), result.first())
        assertEquals(LocalDate.of(2026, 9, 7), result.last())
    }

    @Test
    fun `daily interval 2 every other day`() {
        val rule = RecurrenceRule.daily(interval = 2)
        val start = LocalDate.of(2026, 9, 1)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 9, 10))
        // 9/1, 9/3, 9/5, 9/7, 9/9 共 5 天
        assertEquals(5, result.size)
        assertEquals(listOf(1, 3, 5, 7, 9).map { LocalDate.of(2026, 9, it) }, result)
    }

    // ===== WEEKLY =====

    @Test
    fun `weekly MO and WE from 2026-09-07 (Mon)`() {
        val rule = RecurrenceRule.weekly(days = setOf(WeekDay.MONDAY, WeekDay.WEDNESDAY))
        val start = LocalDate.of(2026, 9, 7)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 9, 21))
        // 9/7 Mon, 9/9 Wed, 9/14 Mon, 9/16 Wed, 9/21 Mon 共 5 天
        assertEquals(5, result.size)
        assertEquals(LocalDate.of(2026, 9, 7), result[0])
        assertEquals(LocalDate.of(2026, 9, 9), result[1])
        assertEquals(LocalDate.of(2026, 9, 14), result[2])
        assertEquals(LocalDate.of(2026, 9, 16), result[3])
        assertEquals(LocalDate.of(2026, 9, 21), result[4])
    }

    @Test
    fun `weekly without BYDAY jumps one week per interval`() {
        val rule = RecurrenceRule.weekly()
        val start = LocalDate.of(2026, 9, 7)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 9, 28))
        // 每周同一天：9/7, 9/14, 9/21, 9/28 共 4 周
        assertEquals(4, result.size)
    }

    @Test
    fun `weekly interval 2 biweekly - same day every 2 weeks`() {
        // Pure WEEKLY interval=2 (no BYDAY): every other Friday
        val rule = RecurrenceRule.weekly(interval = 2)
        val start = LocalDate.of(2026, 9, 4) // Friday
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 10, 16))
        // 9/4, 9/18, 10/2, 10/16 共 4 次
        assertEquals(4, result.size)
        assertEquals(LocalDate.of(2026, 9, 4), result[0])
        assertEquals(LocalDate.of(2026, 10, 16), result[3])
    }

    // Phase 31：WEEKLY interval>1 + BYDAY 的语义**已实现**（见文件末尾的专项用例）：
    // 锚点所在周 = 第 0 周，每 interval 周命中一次，BYDAY 列的是该周期内的星期几。

    // ===== MONTHLY =====

    @Test
    fun `monthly day 15 each month`() {
        val rule = RecurrenceRule.monthly(byMonthDay = setOf(15))
        val start = LocalDate.of(2026, 1, 15)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 4, 30))
        // 1/15, 2/15, 3/15, 4/15 共 4 月
        assertEquals(4, result.size)
        assertTrue(result.all { it.dayOfMonth == 15 })
    }

    @Test
    fun `monthly last day of month using BYMONTHDAY -1`() {
        val rule = RecurrenceRule.monthly(byMonthDay = setOf(-1))
        val start = LocalDate.of(2026, 2, 28) // 2 月最后一天
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 5, 31))
        // 2/28, 3/31, 4/30, 5/31 共 4 月
        assertEquals(4, result.size)
        assertEquals(LocalDate.of(2026, 2, 28), result[0])
        assertEquals(LocalDate.of(2026, 3, 31), result[1])
        assertEquals(LocalDate.of(2026, 4, 30), result[2])
        assertEquals(LocalDate.of(2026, 5, 31), result[3])
    }

    @Test
    fun `monthly interval 2 every two months - day 1`() {
        // Pure MONTHLY interval=2 (no BYMONTHDAY): every 2 months on same day as start
        val rule = RecurrenceRule.monthly(interval = 2)
        val start = LocalDate.of(2026, 1, 15)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 7, 31))
        // 1/15, 3/15, 5/15, 7/15 共 4 次
        assertEquals(4, result.size)
    }

    // Phase 31：MONTHLY interval>1 + BYMONTHDAY 的语义**已实现**（见文件末尾的专项用例）：
    // 每 interval 个月命中一次，BYMONTHDAY 列的是该月内的号数。

    // ===== YEARLY =====

    @Test
    fun `yearly October Friday -1 (last Friday of October)`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.YEARLY,
            byMonth = setOf(10),
            byDay = setOf(WeekDay.FRIDAY),
            bySetPos = setOf(-1),
        )
        val start = LocalDate.of(2026, 10, 30) // 2026 年 10 月最后一个周五
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2028, 12, 31))
        // 2026/10/30, 2027/10/29, 2028/10/27 共 3 年
        assertEquals(3, result.size)
        assertEquals(LocalDate.of(2026, 10, 30), result[0])
        assertEquals(LocalDate.of(2027, 10, 29), result[1])
        assertEquals(LocalDate.of(2028, 10, 27), result[2])
    }

    @Test
    fun `yearly January 1 each year`() {
        // "January 1 each year" = YEARLY + byMonth={1} + byMonthDay={1}
        val rule = RecurrenceRule(freq = RecurrenceFreq.YEARLY, byMonth = setOf(1), byMonthDay = setOf(1))
        val start = LocalDate.of(2026, 1, 1)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2028, 12, 31))
        // 2026/1/1, 2027/1/1, 2028/1/1 共 3 年
        assertEquals(3, result.size)
        assertTrue(result.all { it.monthValue == 1 && it.dayOfMonth == 1 })
    }

    // ===== COUNT / UNTIL 截断 =====

    @Test
    fun `count limits occurrences`() {
        val rule = RecurrenceRule(freq = RecurrenceFreq.DAILY, count = 3)
        val start = LocalDate.of(2026, 9, 1)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 12, 31))
        assertEquals(3, result.size)
        assertEquals(LocalDate.of(2026, 9, 3), result.last())
    }

    @Test
    fun `until cuts at end date inclusive`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.DAILY,
            until = LocalDate.of(2026, 9, 5),
        )
        val start = LocalDate.of(2026, 9, 1)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 12, 31))
        // 9/1..9/5 含首尾共 5 天
        assertEquals(5, result.size)
        assertEquals(LocalDate.of(2026, 9, 5), result.last())
    }

    @Test
    fun `start after until returns empty`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.DAILY,
            until = LocalDate.of(2026, 9, 1),
        )
        val start = LocalDate.of(2026, 9, 10) // 已在 until 之后
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 12, 31))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `rangeEnd before start returns empty`() {
        val rule = RecurrenceRule.daily()
        val result = RecurrenceExpander.expand(
            start = LocalDate.of(2026, 9, 10),
            rule = rule,
            rangeEnd = LocalDate.of(2026, 9, 1),
        )
        assertTrue(result.isEmpty())
    }

    // ===== EventOccurrence 标记 =====

    @Test
    fun `expandOccurrences marks first as not recurring`() {
        val rule = RecurrenceRule(freq = RecurrenceFreq.DAILY, count = 3)
        val start = LocalDate.of(2026, 9, 1)
        val result = RecurrenceExpander.expandOccurrences(start, rule, LocalDate.of(2026, 12, 31))
        assertEquals(3, result.size)
        assertEquals(false, result[0].isRecurring)
        assertEquals(true, result[1].isRecurring)
        assertEquals(true, result[2].isRecurring)
    }

    @Test
    fun `expandOccurrences preserves date order`() {
        val rule = RecurrenceRule.weekly(days = setOf(WeekDay.MONDAY))
        val start = LocalDate.of(2026, 9, 7)
        val result = RecurrenceExpander.expandOccurrences(start, rule, LocalDate.of(2026, 10, 31))
        // 9/7, 9/14, 9/21, 9/28, 10/5, 10/12, 10/19, 10/26 共 8 周
        assertEquals(8, result.size)
        assertEquals(LocalDate.of(2026, 9, 7), result.first().date)
        assertEquals(LocalDate.of(2026, 10, 26), result.last().date)
    }

    // ===== 边界 =====

    @Test
    fun `first occurrence is start if matches BYDAY`() {
        // start = 周一，BYDAY = 周一 → first = start
        val rule = RecurrenceRule.weekly(days = setOf(WeekDay.MONDAY))
        val start = LocalDate.of(2026, 9, 7) // 周一
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 9, 14))
        assertEquals(LocalDate.of(2026, 9, 7), result.first())
    }

    @Test
    fun `first occurrence skips start if start weekday does not match BYDAY`() {
        // start = 周一，BYDAY = 周三 → first 应跳到最近的周三
        val rule = RecurrenceRule.weekly(days = setOf(WeekDay.WEDNESDAY))
        val start = LocalDate.of(2026, 9, 7) // 周一
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2026, 9, 14))
        assertEquals(LocalDate.of(2026, 9, 9), result.first())
    }

    @Test
    fun `large range does not exceed MAX_OCCURRENCES safety limit`() {
        val rule = RecurrenceRule.daily()
        val start = LocalDate.of(2026, 1, 1)
        val result = RecurrenceExpander.expand(start, rule, LocalDate.of(2027, 1, 1))
        // 安全上限 366，应该不会无限增长
        assertTrue(result.size <= 366)
    }

    // ===== Phase 31：INTERVAL 语义（WEEKLY + BYDAY / MONTHLY + BYMONTHDAY） =====

    @Test
    fun `weekly interval 2 with BYDAY only hits every other week`() {
        // 锚点 2026-09-07（周一），wkst=MONDAY → 第 0 周 = 9/7~9/13
        // INTERVAL=2 → 只有第 0、2、4… 周命中（以前是每一个周一 / 周三都命中）
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.WEEKLY,
            interval = 2,
            byDay = setOf(WeekDay.MONDAY, WeekDay.WEDNESDAY),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 9, 7),
            rule,
            LocalDate.of(2026, 10, 19),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 9, 9),
                LocalDate.of(2026, 9, 21),
                LocalDate.of(2026, 9, 23),
                LocalDate.of(2026, 10, 5),
                LocalDate.of(2026, 10, 7),
                LocalDate.of(2026, 10, 19),
            ),
            result,
        )
    }

    @Test
    fun `monthly interval 2 with BYMONTHDAY hits every other month`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.MONTHLY,
            interval = 2,
            byMonthDay = setOf(15),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 1, 15),
            rule,
            LocalDate.of(2026, 7, 31),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15),
                LocalDate.of(2026, 5, 15),
                LocalDate.of(2026, 7, 15),
            ),
            result,
        )
    }

    // ===== Phase 31：月末漂移 =====

    @Test
    fun `monthly on the 31st skips months without a 31st`() {
        // 以前 1/31 → 2/28 → 3/28 越漂越远，之后再也回不到 31 号
        val rule = RecurrenceRule(freq = RecurrenceFreq.MONTHLY)
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 1, 31),
            rule,
            LocalDate.of(2026, 7, 31),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 5, 31),
                LocalDate.of(2026, 7, 31),
            ),
            result,
        )
    }

    @Test
    fun `yearly on Feb 29 skips non-leap years`() {
        val rule = RecurrenceRule(freq = RecurrenceFreq.YEARLY)
        val result = RecurrenceExpander.expand(
            LocalDate.of(2024, 2, 29),
            rule,
            LocalDate.of(2028, 12, 31),
        )
        assertEquals(
            listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2028, 2, 29)),
            result,
        )
    }

    // ===== Phase 31：BYSETPOS 的候选集范围 =====

    @Test
    fun `yearly BYSETPOS picks the last Friday of the year`() {
        // 以前候选集固定在「月内」取 → 每年冒出 12 个「当月最后一个周五」
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.YEARLY,
            byDay = setOf(WeekDay.FRIDAY),
            bySetPos = setOf(-1),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 1, 1),
            rule,
            LocalDate.of(2028, 12, 31),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 25),
                LocalDate.of(2027, 12, 31),
                LocalDate.of(2028, 12, 29),
            ),
            result,
        )
    }

    // ===== Phase 31：BYDAY 序号前缀 =====

    @Test
    fun `monthly BYDAY ordinal 1 is the first Monday of the month`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.MONTHLY,
            byDay = setOf(WeekDay.MONDAY),
            byDayOrdinals = mapOf(WeekDay.MONDAY to 1),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 9, 1),
            rule,
            LocalDate.of(2026, 12, 31),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 10, 5),
                LocalDate.of(2026, 11, 2),
                LocalDate.of(2026, 12, 7),
            ),
            result,
        )
    }

    @Test
    fun `monthly BYDAY ordinal -1 is the last Friday of the month`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.MONTHLY,
            byDay = setOf(WeekDay.FRIDAY),
            byDayOrdinals = mapOf(WeekDay.FRIDAY to -1),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 9, 1),
            rule,
            LocalDate.of(2026, 12, 31),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 9, 25),
                LocalDate.of(2026, 10, 30),
                LocalDate.of(2026, 11, 27),
                LocalDate.of(2026, 12, 25),
            ),
            result,
        )
    }

    // ===== Phase 31：EXDATE =====

    @Test
    fun `exDates remove the excluded occurrence`() {
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.WEEKLY,
            // ⚠️ COUNT=3 是这条用例的**关键**，别把它删了。
            //
            // recurrence set = 9/7、9/14、9/21（COUNT=3 就这么多），EXDATE 再从这 3 次里
            // 剔掉 9/14 → 实际只出现 2 次（RFC 5545：COUNT 作用于 recurrence set，
            // EXDATE 在其后剔除）。所以期望值是 2 个，而不是 3 个。
            //
            // 反过来看：**没有 COUNT** 时规则会一直排到窗口末尾（9/28），
            // 那样结果就该是 3 个 —— 见下面那条 `exDates remove the excluded occurrence without COUNT`。
            count = 3,
            byDay = setOf(WeekDay.MONDAY),
            exDates = setOf(LocalDate.of(2026, 9, 14)),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 9, 7),
            rule,
            LocalDate.of(2026, 9, 28),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 9, 7), LocalDate.of(2026, 9, 21)),
            result,
        )
    }

    @Test
    fun `exDates remove the excluded occurrence without COUNT`() {
        // 没有 COUNT：窗口内的每个周一都是 occurrence，被排除的那天照样消失。
        // 这里排除 9/28（窗口最后一天）—— 它不该出现在结果里。
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.WEEKLY,
            byDay = setOf(WeekDay.MONDAY),
            exDates = setOf(LocalDate.of(2026, 9, 28)),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 9, 7),
            rule,
            LocalDate.of(2026, 9, 28),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 9, 14),
                LocalDate.of(2026, 9, 21),
            ),
            result,
        )
    }

    @Test
    fun `exDate does not give back a COUNT slot`() {
        // COUNT=3 的 set 是 9/7、9/14、9/21；排除 9/7 后只剩 2 次 ——
        // 排除**不会**让第 4 次（9/28）补进来（COUNT 作用于 set，EXDATE 在其后剔除）
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.WEEKLY,
            count = 3,
            byDay = setOf(WeekDay.MONDAY),
            exDates = setOf(LocalDate.of(2026, 9, 7)),
        )
        val result = RecurrenceExpander.expand(
            LocalDate.of(2026, 9, 7),
            rule,
            LocalDate.of(2026, 9, 28),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 21)),
            result,
        )
    }

    // ===== Phase 31：窗口展开（查询层用） =====

    @Test
    fun `expandInRange returns only occurrences inside the window`() {
        // 锚点在两年前 —— 窗口之前的 occurrence 不收集（但照样计入 COUNT）
        val rule = RecurrenceRule.daily()
        val result = RecurrenceExpander.expandInRange(
            anchor = LocalDate.of(2024, 1, 1),
            rule = rule,
            rangeStart = LocalDate.of(2026, 9, 7),
            rangeEnd = LocalDate.of(2026, 9, 9),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 9, 8),
                LocalDate.of(2026, 9, 9),
            ),
            result,
        )
    }

    @Test
    fun `expandInRange drops excluded occurrences inside the window`() {
        // 窗口里的 9/8 被排除 → 不出现在结果里；
        // 窗口外的 2024/1/2 也被排除，但那天本来就不会被收集，所以看不出差别
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.DAILY,
            exDates = setOf(
                LocalDate.of(2026, 9, 8),
                LocalDate.of(2024, 1, 2),
            ),
        )
        val result = RecurrenceExpander.expandInRange(
            anchor = LocalDate.of(2024, 1, 1),
            rule = rule,
            rangeStart = LocalDate.of(2026, 9, 7),
            rangeEnd = LocalDate.of(2026, 9, 9),
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 9, 9),
            ),
            result,
        )
    }

    @Test
    fun `expandInRange counts occurrences before the window against COUNT`() {
        // COUNT=3 的 set 是 9/7、9/14、9/21；窗口从 9/14 开始 → 只收集到 9/14、9/21。
        // 9/7 在窗口之前：它**只计数不收集**，但照样占了 COUNT 的一个名额 ——
        // 所以第 4 次（9/28）不会出现（哪怕 9/7 正好是被排除的那天）。
        val rule = RecurrenceRule(
            freq = RecurrenceFreq.WEEKLY,
            count = 3,
            byDay = setOf(WeekDay.MONDAY),
            exDates = setOf(LocalDate.of(2026, 9, 7)),
        )
        val result = RecurrenceExpander.expandInRange(
            anchor = LocalDate.of(2026, 9, 7),
            rule = rule,
            rangeStart = LocalDate.of(2026, 9, 14),
            rangeEnd = LocalDate.of(2026, 9, 28),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 21)),
            result,
        )
    }
}