package com.example.personalassistant.core.lunar

import com.nlf.calendar.Lunar
import java.time.LocalDate

/**
 * Phase 31：传统节日的**公历日期从农历库算**，不再手写死数字。
 *
 * ## 为什么不能手写
 *
 * 农历月有大小（29 / 30 天），还会**闰月**。
 * 手算「农历七月初七是公历几号」需要把从春节到目标日的所有月份长度累加 ——
 * 一步错就差一天，肉眼完全看不出来。
 *
 * Phase 31 实测：手写的 2026 年七夕 / 重阳 / 冬至**三处都错了**，
 * 而且错得「看起来很合理」（都是月末、都是 29 / 30 号那种数字）。
 * 只有用农历库反查才抓得出来。
 *
 * ## 现在怎么算
 *
 * [Lunar.fromYmd] 直接给出「农历 y 年 m 月 d 日」对应的公历日期 ——
 * 闰月、大小月都由库处理，不需要我们累加。
 * 再用公历年做一次筛选：同一个农历日期可能落在两个公历年
 * （比如腊月初八总在公历 1 月，年份比农历年小一岁）。
 *
 * ## 与法定假期的边界
 *
 * 本类只管**农历传统节日**（元宵 / 七夕 / 重阳 / 腊八 / 冬至）。
 * **法定假期的放假区间**和**调休补班日**是国务院逐年公布的，
 * 必须按通知硬编码 —— 那是公告内容，不是历法换算。
 */
object LunarFestivalResolver {

    /**
     * 公历 [year] 年里，农历 [lunarMonth] 月 [lunarDay] 日是几号（epochDay）。
     *
     * @throws IllegalStateException 该农历日期在公历 [year] 年内不存在
     *   （正常年份区间 1900-2099 内不会发生）
     */
    fun lunarDate(year: Int, lunarMonth: Int, lunarDay: Int): Long {
        // 农历年与公历年错开最多一年：腊月在公历 1 月时，农历年比公历年小一岁
        for (lunarYear in year - 1..year) {
            val solar = Lunar.fromYmd(lunarYear, lunarMonth, lunarDay).solar
            val date = LocalDate.of(solar.year, solar.month, solar.day)
            if (date.year == year) return date.toEpochDay()
        }
        error("农历 $lunarMonth 月 $lunarDay 日在公历 $year 年内找不到对应日期")
    }

    /**
     * 冬至（公历）。
     *
     * ## 为什么不能用公式
     *
     * 常见的「冬至日公式」算出来的是**公历日期**，
     * 而中国历法按**北京时间**判定：冬至瞬间落在哪一天，那天就是冬至。
     *
     * 2025 年的冬至瞬间是 12/21 23:03 UTC = **12/22 07:03 北京时间**
     * → 中国历法里 2025 年冬至是 **12 月 22 日**，公式却给出 12 月 21 日。
     *
     * 所以这里用农历库的节气表。库的 [com.nlf.calendar.Solar.TIME_ZONE] 固定是 GMT+8，
     * 拿到的日期本身就是北京时间口径。
     *
     * ## 冬至在节气表里有**两个键**
     *
     * lunar-java 的节气表按「国标以冬至为首个气令」排列，
     * 于是同一个冬至瞬间在表里出现两次，**年份错开一年**：
     * - `冬至` —— 该**农历年**表里排在上一年 12 月（气令序列从大雪起算）
     * - `DONG_ZHI` —— 该**农历年**表里排在本年 12 月（补齐紫金山节气序列）
     *
     * 只查一个键会漏掉一年，所以两个都查，取落在目标公历年的那个。
     */
    fun winterSolstice(year: Int): Long {
        for (lunarYear in year - 1..year + 1) {
            val table = Lunar.fromYmd(lunarYear, 1, 1).jieQiTable
            for (key in DONG_ZHI_KEYS) {
                val solar = table[key] ?: continue
                val date = LocalDate.of(solar.year, solar.month, solar.day)
                if (date.year == year) return date.toEpochDay()
            }
        }
        error("公历 $year 年的冬至找不到对应日期")
    }

    /** 库里代表冬至的两个键（见 [winterSolstice] 的说明） */
    private val DONG_ZHI_KEYS = listOf("DONG_ZHI", "冬至")
}
