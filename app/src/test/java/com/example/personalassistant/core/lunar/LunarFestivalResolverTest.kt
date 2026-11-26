package com.example.personalassistant.core.lunar

import com.nlf.calendar.Lunar
import com.nlf.calendar.Solar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 31：[LunarFestivalResolver] 单元测试。
 *
 * 核心价值：**锁死**传统节日的公历日期。
 * 这些数字以前是手写死在 [com.example.personalassistant.core.holiday.model.PresetHolidays] 里的，
 * 手算农历月长（含大小月 / 闰月）极易差一天，而且错得很「像对的」。
 *
 * Phase 31 实测：手写的 2026 年重阳写成 10/29，正确是 **10/18** —— 差了 11 天，
 * 但单看「10-29」这个数字完全像那么回事，肉眼根本挑不出来。
 *
 * 所以这里的期望值全部来自农历库本身，并且额外用
 * 「该日农历库自己报不报这个节气」做交叉验证。
 */
class LunarFestivalResolverTest {

    private fun date(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).toString()

    // ---- 期望值（来自农历库，Phase 31 探针实测）----

    @Test
    fun `元宵 农历正月十五`() {
        assertEquals("2025-02-12", date(LunarFestivalResolver.lunarDate(2025, 1, 15)))
        assertEquals("2026-03-03", date(LunarFestivalResolver.lunarDate(2026, 1, 15)))
        assertEquals("2027-02-20", date(LunarFestivalResolver.lunarDate(2027, 1, 15)))
    }

    @Test
    fun `端午 农历五月初五`() {
        assertEquals("2025-05-31", date(LunarFestivalResolver.lunarDate(2025, 5, 5)))
        assertEquals("2026-06-19", date(LunarFestivalResolver.lunarDate(2026, 5, 5)))
    }

    @Test
    fun `七夕 农历七月初七`() {
        assertEquals("2025-08-29", date(LunarFestivalResolver.lunarDate(2025, 7, 7)))
        assertEquals("2026-08-19", date(LunarFestivalResolver.lunarDate(2026, 7, 7)))
    }

    @Test
    fun `中秋 农历八月十五`() {
        assertEquals("2025-10-06", date(LunarFestivalResolver.lunarDate(2025, 8, 15)))
        assertEquals("2026-09-25", date(LunarFestivalResolver.lunarDate(2026, 8, 15)))
    }

    @Test
    fun `重阳 农历九月初九`() {
        assertEquals("2025-10-29", date(LunarFestivalResolver.lunarDate(2025, 9, 9)))
        // 回归：旧数据写成了 2026-10-29，正确是 **10-18**
        assertEquals("2026-10-18", date(LunarFestivalResolver.lunarDate(2026, 9, 9)))
    }

    @Test
    fun `腊八 农历腊月初八`() {
        assertEquals("2025-01-07", date(LunarFestivalResolver.lunarDate(2025, 12, 8)))
        assertEquals("2026-01-26", date(LunarFestivalResolver.lunarDate(2026, 12, 8)))
    }

    @Test
    fun `正月初一就是春节 除夕是它的前一天`() {
        assertEquals("2025-01-29", date(LunarFestivalResolver.lunarDate(2025, 1, 1)))
        assertEquals("2026-02-17", date(LunarFestivalResolver.lunarDate(2026, 1, 1)))
        assertEquals("2027-02-06", date(LunarFestivalResolver.lunarDate(2027, 1, 1)))
    }

    // ---- 冬至 ----

    @Test
    fun `冬至落在12月`() {
        assertEquals("2025-12-21", date(LunarFestivalResolver.winterSolstice(2025)))
        assertEquals("2026-12-22", date(LunarFestivalResolver.winterSolstice(2026)))
        assertEquals("2027-12-22", date(LunarFestivalResolver.winterSolstice(2027)))
    }

    /**
     * 交叉验证：解析器给出的冬至那天，农历库**自己**也报「冬至」。
     *
     * 这样即使库里节气表的键名或顺序变了，这个测试也会红 ——
     * 不会因为「取到了某个日期」就以为是对的。
     */
    @Test
    fun `冬至日 农历库自己也报冬至`() {
        for (year in 2025..2030) {
            val resolved = LocalDate.ofEpochDay(LunarFestivalResolver.winterSolstice(year))
            val lunar = Solar.fromYmd(resolved.year, resolved.monthValue, resolved.dayOfMonth).lunar
            assertEquals(
                "$year 年 ${resolved} 农历库应报「冬至」，实际报「${lunar.jieQi}」",
                "冬至",
                lunar.jieQi,
            )
        }
    }

    @Test
    fun `冬至不会落到11月或1月`() {
        for (year in 2025..2035) {
            val d = LocalDate.ofEpochDay(LunarFestivalResolver.winterSolstice(year))
            assertTrue("$year 冬至应是 12 月，实际 $d", d.monthValue == 12)
            assertTrue("$year 冬至应在 12/20 ~ 12/23，实际 $d", d.dayOfMonth in 20..23)
        }
    }

    // ---- 边界 ----

    @Test
    fun `腊月不一定有三十天 除夕要用正月初一减一天来推`() {
        // 2025 除夕 = 2025-01-28 = 腊月廿九 → 腊月 2024 只有廿九天，
        // 直接问「腊月三十」会抛异常。
        val threw = runCatching { LunarFestivalResolver.lunarDate(2025, 12, 30) }.isFailure
        assertTrue("腊月只有廿九的年份应抛异常", threw)

        // 除夕的正确算法：正月初一的前一天
        assertEquals("2025-01-28", date(LunarFestivalResolver.lunarDate(2025, 1, 1) - 1))
        assertEquals("2026-02-16", date(LunarFestivalResolver.lunarDate(2026, 1, 1) - 1))
        assertEquals("2027-02-05", date(LunarFestivalResolver.lunarDate(2027, 1, 1) - 1))
    }

    @Test
    fun `库支持范围内不会抛异常`() {
        for (year in 2025..2027) {
            // 正月初一 / 十五 / 除夕 都要能算出来
            LunarFestivalResolver.lunarDate(year, 1, 1)
            LunarFestivalResolver.lunarDate(year, 1, 15)
            LunarFestivalResolver.winterSolstice(year)
        }
    }

    @Test
    fun `农历库里 正月初一那天确实标着春节`() {
        val sf = LunarFestivalResolver.lunarDate(2026, 1, 1)
        val lunar = Solar.fromYmd(2026, 2, 17).lunar
        assertTrue("正月初一应标着春节，实际 ${lunar.festivals}", lunar.festivals.contains("春节"))
        assertEquals("2026-02-17", date(sf))
    }
}
