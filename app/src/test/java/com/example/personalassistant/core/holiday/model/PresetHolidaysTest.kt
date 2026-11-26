package com.example.personalassistant.core.holiday.model

import com.example.personalassistant.core.lunar.DefaultLunarCalendar
import com.example.personalassistant.core.lunar.LunarCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 8 Sub-step 7 + Phase 31：预置节假日数据完整性测试
 *
 * ## Phase 31 为什么重写这个测试
 *
 * 修复前的测试全是「断言硬编码值等于硬编码值」：
 *
 * ```kotlin
 * val feb17 = PRESETS.filter { it.dateEpochDay == LocalDate.of(2026, 2, 17).toEpochDay() }
 * assertEquals(1, feb17.size)
 * ```
 *
 * 这类断言**改错了也照样绿** —— 预置数据里 2/17 的 note 写错了，
 * 测试只检查「有一条记录」，不检查「它对不对」。
 *
 * 真实的缺陷是：
 * - 2026 春节整块错位一天（20501 标成「除夕」，实际是正月初一）
 * - 2026 春节只覆盖 7 天，官方是 9 天（少 2/15、2/16）
 * - 2025/2026 的多个放假区间缺一半（劳动节缺 5/4、5/5……）
 * - 2026-09-27 被错标成 WORKDAY，实际是中秋假期最后一天
 *
 * 所以新测试分两层：
 * 1. **对公告**：放假区间与补班日逐条对照国务院办公厅通知
 * 2. **对农历库**：带农历标注的条目用 [LunarCalendar] 反查，农历日必须对得上
 */
class PresetHolidaysTest {

    private val lunar: LunarCalendar = DefaultLunarCalendar()

    /** epochDay → 该日本地 00:00 的时间戳 */
    private fun millisOf(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay)
            .atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun epochOf(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).toEpochDay()

    // ========================================================================
    // 第 1 层：对国务院办公厅通知
    // ========================================================================

    /**
     * 2025 年：国办发明电〔2024〕12号
     *
     * 一、元旦：1月1日放假1天，不调休。
     * 二、春节：1月28日至2月4日放假调休，共8天。1月26日、2月8日上班。
     * 三、清明节：4月4日至6日放假，共3天。
     * 四、劳动节：5月1日至5日放假调休，共5天。4月27日上班。
     * 五、端午节：5月31日至6月2日放假，共3天。
     * 六、国庆节、中秋节：10月1日至8日放假调休，共8天。9月28日、10月11日上班。
     */
    @Test
    fun `2025 放假区间与补班日 逐条对照国办发明电2024-12号`() {
        val year = 2025
        // 各节日的放假区间（含首尾）
        val officialHolidays = mapOf(
            "元旦" to listOf(1 to 1),
            "春节" to listOf(1 to 28, 2 to 4),
            "清明节" to listOf(4 to 4, 4 to 6),
            "劳动节" to listOf(5 to 1, 5 to 5),
            "端午节" to listOf(5 to 31, 6 to 2),
            "国庆节" to listOf(10 to 1, 10 to 8),
        )
        // 各节日的补班日（公历）
        val officialWorkdays = listOf(
            1 to 26, // 春节调休
            2 to 8,  // 春节调休
            4 to 27, // 劳动节调休
            9 to 28, // 国庆调休
            10 to 11, // 国庆调休
        )

        // --- 放假区间：区间内**每一天**都必须是 HOLIDAY
        for ((name, range) in officialHolidays) {
            val (startMonth, startDay) = range.first()
            val (endMonth, endDay) = range.last()
            val start = epochOf(year, startMonth, startDay)
            val end = epochOf(year, endMonth, endDay)
            for (epochDay in start..end) {
                val holidays = PresetHolidays.PRESETS.filter {
                    it.dateEpochDay == epochDay && it.type == HolidayType.HOLIDAY
                }
                assertTrue(
                    "${LocalDate.ofEpochDay(epochDay)} 应该是「$name」假期，但预置数据里没有",
                    holidays.isNotEmpty(),
                )
            }
        }

        // --- 中秋节：10/6 单列（2025 年国庆中秋合并放假 8 天）
        val midAutumn = PresetHolidays.PRESETS.filter {
            it.dateEpochDay == epochOf(year, 10, 6) && it.type == HolidayType.HOLIDAY
        }
        assertEquals(1, midAutumn.size)
        assertEquals("中秋节", midAutumn[0].name)

        // --- 补班日：每一条都必须是 WORKDAY
        for ((month, day) in officialWorkdays) {
            val epochDay = epochOf(year, month, day)
            val workdays = PresetHolidays.PRESETS.filter {
                it.dateEpochDay == epochDay && it.type == HolidayType.WORKDAY
            }
            assertTrue(
                "${LocalDate.of(year, month, day)} 应该是补班日，但预置数据里没有",
                workdays.isNotEmpty(),
            )
        }

        // --- 反向：补班日**不能多**（多一条就意味着某天明明放假却要上班）
        val expectedWorkdayEpochDays = officialWorkdays
            .map { (month, day) -> epochOf(year, month, day) }
            .toSet()
        val actualWorkdayEpochDays = PresetHolidays.PRESETS
            .filter { it.year == year && it.type == HolidayType.WORKDAY }
            .map { it.dateEpochDay }
            .toSet()
        assertEquals(
            "$year 年的补班日应与公告完全一致（多一条就是「明明放假却要上班」）",
            expectedWorkdayEpochDays,
            actualWorkdayEpochDays,
        )
    }

    /**
     * 2026 年：国办发明电〔2025〕7号
     *
     * 一、元旦：1月1日至3日放假调休，共3天。1月4日上班。
     * 二、春节：2月15日至23日放假调休，共9天。2月14日、2月28日上班。
     * 三、清明节：4月4日至6日放假，共3天。
     * 四、劳动节：5月1日至5日放假调休，共5天。5月9日上班。
     * 五、端午节：6月19日至21日放假，共3天。
     * 六、中秋节：9月25日至27日放假，共3天。
     * 七、国庆节：10月1日至7日放假调休，共7天。9月20日、10月10日上班。
     */
    @Test
    fun `2026 放假区间与补班日 逐条对照国办发明电2025-7号`() {
        val year = 2026
        val officialHolidays = mapOf(
            "元旦" to listOf(1 to 1, 1 to 3),
            "春节" to listOf(2 to 15, 2 to 23),
            "清明节" to listOf(4 to 4, 4 to 6),
            "劳动节" to listOf(5 to 1, 5 to 5),
            "端午节" to listOf(6 to 19, 6 to 21),
            "中秋节" to listOf(9 to 25, 9 to 27),
            "国庆节" to listOf(10 to 1, 10 to 7),
        )
        val officialWorkdays = listOf(
            1 to 4,  // 元旦调休
            2 to 14, // 春节调休
            2 to 28, // 春节调休
            5 to 9,  // 劳动节调休
            9 to 20, // 国庆调休
            10 to 10, // 国庆调休
        )

        for ((name, range) in officialHolidays) {
            val (startMonth, startDay) = range.first()
            val (endMonth, endDay) = range.last()
            val start = epochOf(year, startMonth, startDay)
            val end = epochOf(year, endMonth, endDay)
            for (epochDay in start..end) {
                val holidays = PresetHolidays.PRESETS.filter {
                    it.dateEpochDay == epochDay && it.type == HolidayType.HOLIDAY
                }
                assertTrue(
                    "${LocalDate.ofEpochDay(epochDay)} 应该是「$name」假期，但预置数据里没有",
                    holidays.isNotEmpty(),
                )
            }
        }

        val expectedWorkdayEpochDays = officialWorkdays
            .map { (month, day) -> epochOf(year, month, day) }
            .toSet()
        val actualWorkdayEpochDays = PresetHolidays.PRESETS
            .filter { it.year == year && it.type == HolidayType.WORKDAY }
            .map { it.dateEpochDay }
            .toSet()
        assertEquals(
            "$year 年的补班日应与公告完全一致",
            expectedWorkdayEpochDays,
            actualWorkdayEpochDays,
        )
    }

    /**
     * Phase 31 专项：2026 春节必须是 **9 天**（2/15 ~ 2/23）。
     *
     * 修复前只有 7 天（2/17 ~ 2/23），少了 2/15（腊月廿八）和 2/16（除夕）。
     */
    @Test
    fun `2026 春节必须是2月15日至23日共9天`() {
        val start = epochOf(2026, 2, 15)
        val end = epochOf(2026, 2, 23)
        val springFestivals = PresetHolidays.PRESETS.filter {
            it.dateEpochDay in start..end &&
                it.type == HolidayType.HOLIDAY &&
                it.name == "春节"
        }
        assertEquals("2026 春节假期应为 9 天", 9, springFestivals.size)
        assertEquals(start, springFestivals.minOf { it.dateEpochDay })
        assertEquals(end, springFestivals.maxOf { it.dateEpochDay })
    }

    /**
     * Phase 31 专项：2025 春节必须是 **8 天**（1/28 ~ 2/4）。
     */
    @Test
    fun `2025 春节必须是1月28日至2月4日共8天`() {
        val start = epochOf(2025, 1, 28)
        val end = epochOf(2025, 2, 4)
        val springFestivals = PresetHolidays.PRESETS.filter {
            it.dateEpochDay in start..end &&
                it.type == HolidayType.HOLIDAY &&
                it.name == "春节"
        }
        assertEquals("2025 春节假期应为 8 天", 8, springFestivals.size)
    }

    /**
     * Phase 31 专项：2026-09-27 是**中秋假期最后一天**，绝不是补班日。
     *
     * 修复前把它错标成 WORKDAY「国庆前调休」——
     * 后果是用户在 9/27（放假中）安排事情，App 反而提醒「这天要上班」。
     */
    @Test
    fun `2026-09-27 是中秋假期不是补班日`() {
        val epochDay = epochOf(2026, 9, 27)
        val workdays = PresetHolidays.PRESETS.filter {
            it.dateEpochDay == epochDay && it.type == HolidayType.WORKDAY
        }
        assertTrue("2026-09-27 不该是补班日", workdays.isEmpty())

        val holidays = PresetHolidays.PRESETS.filter {
            it.dateEpochDay == epochDay && it.type == HolidayType.HOLIDAY
        }
        assertEquals(1, holidays.size)
        assertEquals("中秋节", holidays[0].name)
    }

    // ========================================================================
    // 第 2 层：对农历库（反查校验 note）
    // ========================================================================

    /**
     * 标了「农历正月初一」的那条，反查农历库后 `day` 必须真的是 1。
     *
     * 这条断言直接钉死「春节块偏移一天」这类缺陷 ——
     * 只要有人在硬编码日历里写错农历日对应关系，测试立刻红。
     */
    @Test
    fun `标为正月初一的条目 其农历日必须真的是初一`() {
        val springFestivals = PresetHolidays.PRESETS.filter {
            it.note == "农历正月初一"
        }
        assertTrue("预置数据里应有春节（正月初一）条目", springFestivals.isNotEmpty())

        for (entry in springFestivals) {
            val lunarDate = lunar.toLunarDate(millisOf(entry.dateEpochDay))
            assertEquals(
                "epochDay ${entry.dateEpochDay}（${entry.year} 年）被标为正月初一，" +
                    "但农历库算出 day=${lunarDate.day}",
                1,
                lunarDate.day,
            )
            assertEquals(
                "epochDay ${entry.dateEpochDay} 的农历月份应为正月",
                1,
                lunarDate.month,
            )
        }
    }

    /**
     * 标了「除夕」的那条，必须**紧挨在**同年的正月初一之前。
     *
     * 只断言「除夕 = 初一 - 1 天」抓不住「整块一起偏移一天」，
     * 所以这条要配合上一条一起看：
     * - 上条保证「正月初一」那格真的落在农历初一
     * - 本条保证「除夕」那格真的落在它前一天
     */
    @Test
    fun `标为除夕的条目 必须紧挨在正月初一之前`() {
        val eveEntries = PresetHolidays.PRESETS.filter { it.note == "除夕" }
        val firstDayEntries = PresetHolidays.PRESETS.filter { it.note == "农历正月初一" }
        assertTrue("预置数据里应有除夕条目", eveEntries.isNotEmpty())
        assertTrue("预置数据里应有正月初一条目", firstDayEntries.isNotEmpty())

        for (eve in eveEntries) {
            val matching = firstDayEntries.filter { it.year == eve.year }
            assertTrue("${eve.year} 年缺正月初一条目", matching.isNotEmpty())
            assertEquals(
                "${eve.year} 年除夕必须正好在正月初一的前一天",
                matching.first().dateEpochDay - 1L,
                eve.dateEpochDay,
            )
        }
    }

    /**
     * 所有带农历日标注的条目，其农历**月 + 日**必须与标注一致。
     *
     * 覆盖元宵（正月十五）、端午（五月初五）、七夕（七月初七）、
     * 重阳（九月初九）、腊八（腊月初八）、中秋（八月十五）。
     *
     * Phase 31：只查「日」不够 —— 七夕标成「九月初九」也能过日检查。
     * 所以月、日一起查。
     */
    @Test
    fun `带农历日标注的条目 其农历月日必须与标注一致`() {
        // note → (农历月, 农历日)
        val expectedByNote = mapOf(
            "农历正月十五" to (1 to 15),
            "农历五月初五" to (5 to 5),
            "农历七月初七" to (7 to 7),
            "农历九月初九" to (9 to 9),
            "农历腊月初八" to (12 to 8),
            "农历八月十五" to (8 to 15),
            "农历腊月二十八" to (12 to 28),
            "农历正月初一" to (1 to 1),
        )

        for ((note, expected) in expectedByNote) {
            val entries = PresetHolidays.PRESETS.filter { it.note == note }
            assertTrue("预置数据里应有「$note」条目", entries.isNotEmpty())
            for (entry in entries) {
                val lunarDate = lunar.toLunarDate(millisOf(entry.dateEpochDay))
                assertEquals(
                    "epochDay ${entry.dateEpochDay} 标注「$note」，农历库算出 ${lunarDate.monthInChinese}${lunarDate.dayInChinese}",
                    expected.first,
                    lunarDate.month,
                )
                assertEquals(
                    "epochDay ${entry.dateEpochDay} 标注「$note」，农历库算出 day=${lunarDate.day}",
                    expected.second,
                    lunarDate.day,
                )
                assertTrue(
                    "epochDay ${entry.dateEpochDay} 不该是闰月",
                    !lunarDate.isLeapMonth,
                )
            }
        }
    }

    // ========================================================================
    // 结构不变式
    // ========================================================================

    @Test
    fun `year range covers 2025 and 2026`() {
        val years = PresetHolidays.PRESETS.map { it.year }.distinct().sorted()
        assertEquals(listOf(2025, 2026), years)
    }

    @Test
    fun `every preset has year matching its date`() {
        PresetHolidays.PRESETS.forEach { entity ->
            val dateYear = LocalDate.ofEpochDay(entity.dateEpochDay).year
            assertEquals(
                "year mismatch for ${entity.name} on epochDay=${entity.dateEpochDay}",
                dateYear,
                entity.year,
            )
        }
    }

    @Test
    fun `no duplicate same-type same-date entries`() {
        // PresetHolidays 里同日同 type 应该只有一条
        val grouped = PresetHolidays.PRESETS.groupBy { it.dateEpochDay to it.type }
        grouped.forEach { (key, entries) ->
            assertEquals(
                "duplicate ${key.first} / ${key.second}: ${entries.map { it.name }}",
                1,
                entries.size,
            )
        }
    }
}
