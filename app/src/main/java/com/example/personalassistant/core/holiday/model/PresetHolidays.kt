package com.example.personalassistant.core.holiday.model

/**
 * Phase 8 Sub-step 7：预置节假日数据（2025 + 2026）
 *
 * ## 数据来源（Phase 31 起：**逐条对照国务院办公厅正式通知**）
 *
 * - 2025 年：《国务院办公厅关于2025年部分节假日安排的通知》
 *   国办发明电〔2024〕12号，2024-11-12 发布
 * - 2026 年：《国务院办公厅关于2026年部分节假日安排的通知》
 *   国办发明电〔2025〕7号，2025-11-04 发布
 *
 * ## Phase 31：修正了什么
 *
 * 修复前这批数据是**手写**的，和国务院通知对不上，导致两类错误：
 *
 * ### 错误一：放假区间缺一半
 *
 * 公告写「劳动节：5月1日至5日放假调休，共5天」，
 * 旧数据只有 5/1、5/2、5/3 三条 —— **5/4、5/5 两天完全没有**。
 * 结果：用户在五一假期的最后两天安排事情，App 不避让。
 *
 * 同类缺失还有：元旦、清明（少 2 天）、端午（少 2 天）、
 * 国庆（少 10/8）、中秋（少 2 天）。
 *
 * ### 错误二：2026 春节块整体错位 + 少两天
 *
 * 公告写「春节：2月15日（农历腊月二十八、周日）至23日（农历正月初七、周一）
 * 放假调休，共9天」。
 *
 * 旧数据把 20501（= 2/17，**正月初一**）标成了「除夕」，
 * 20502（= 2/18，正月初二）标成了「农历正月初一」——
 * note 整体偏移一天。
 *
 * 而且**少了开头两天**（20499 = 2/15、20500 = 2/16 除夕），
 * 只覆盖了 7 天（公告是 9 天）。
 *
 * 后果：整个春节假期的避让与预告整体错一天，
 * 而且真正的除夕当天不避让提醒。
 *
 * ### 错误三：2026-09-27 被错标成「国庆前调休」
 *
 * 旧数据把 20723（= 2026-09-27）标成 WORKDAY，
 * 但公告写「中秋节：9月25日至27日放假，共3天」——
 * 9/27 是**中秋假期**的最后一天，不是补班日。
 * 真正的补班日是 9/20（= 20716）。
 *
 * ## 数据策略
 *
 * - 覆盖**两年**：2025 + 2026（2027 的公告尚未发布，见下）。
 * - **放假区间（HOLIDAY）**：按国务院通知的**每一天**逐条列出，
 *   不做区间压缩 —— 少一天就是用户在那天安排事情不会被避让。
 * - **调休补班（WORKDAY）**：按国务院通知逐条列出。
 * - **传统节日（OBSERVANCE）**：元宵 / 七夕 / 重阳 / 腊八 / 冬至，
 *   这些**不是法定假日**，只展示不避让，日期按农历库口径。
 *   它们的公历对应日由 [com.example.personalassistant.core.lunar.LunarCalendar] 反查核对。
 *
 * ## 关于 2027 年
 *
 * 国务院惯例在**前一年 11 月上旬**发布下一年的放假通知：
 * 2025 年的通知是 2024-11-12 发的，2026 年的是 2025-11-04 发的。
 * 截至本文件更新时（2026-11-24），**2027 年的通知尚未发布**。
 *
 * 所以这里**不写 2027 年的调休数据** ——
 * 编造补班日比缺数据更糟：
 * 缺数据 → 那天按普通工作日处理（保守，不打扰用户）；
 * 编数据 → 明明放假却提醒用户上班（ actively 打扰且误导）。
 *
 * 2027 年的通知发布后，按 [holidays2025] / [holidays2026] 的格式补一段即可。
 *
 * ## 扩年的正确姿势
 *
 * 1. 等国务院通知发布（每年 11 月上旬）
 * 2. 复制 [holidays2026] → [holidays2027]，逐条换成新公告的日期
 * 3. 更新 [YEAR_RANGE]
 * 4. 跑 [PresetHolidaysTest] —— 它会用农历库反查校验每条 note，
 *    数字写错一天立刻红
 */
object PresetHolidays {

    /** 全部预置数据 */
    val PRESETS: List<HolidayEntity> = buildList {
        // ===== 2025 年 =====
        addAll(holidays2025())
        // ===== 2026 年 =====
        addAll(holidays2026())
    }

    // ──────────────────────────── 2025 ────────────────────────────
    //
    // 依据：国办发明电〔2024〕12号（2024-11-12）
    //   一、元旦：1月1日（周三）放假1天，不调休。
    //   二、春节：1月28日（农历除夕、周二）至2月4日（农历正月初七、周二）
    //             放假调休，共8天。1月26日（周日）、2月8日（周六）上班。
    //   三、清明节：4月4日（周五）至6日（周日）放假，共3天。
    //   四、劳动节：5月1日（周四）至5日（周一）放假调休，共5天。4月27日（周日）上班。
    //   五、端午节：5月31日（周六）至6月2日（周一）放假，共3天。
    //   六、国庆节、中秋节：10月1日（周三）至8日（周三）放假调休，共8天。
    //             9月28日（周日）、10月11日（周六）上班。

    private fun holidays2025(): List<HolidayEntity> = listOf(
        // --- 元旦：1/1（周三）放假 1 天，不调休
        e(20089, "元旦", HolidayType.HOLIDAY, 2025),

        // --- 春节：1/28（除夕）~ 2/4（正月初七），共 8 天
        e(20116, "春节", HolidayType.HOLIDAY, 2025, note = "除夕"),
        e(20117, "春节", HolidayType.HOLIDAY, 2025, note = "农历正月初一"),
        e(20118, "春节", HolidayType.HOLIDAY, 2025),
        e(20119, "春节", HolidayType.HOLIDAY, 2025),
        e(20120, "春节", HolidayType.HOLIDAY, 2025),
        e(20121, "春节", HolidayType.HOLIDAY, 2025),
        e(20122, "春节", HolidayType.HOLIDAY, 2025),
        e(20123, "春节", HolidayType.HOLIDAY, 2025, note = "正月初七"),
        // 春节调休：1/26（周日）、2/8（周六）上班
        e(20114, "春节前调休", HolidayType.WORKDAY, 2025, note = "国务院补班"),
        e(20127, "春节后调休", HolidayType.WORKDAY, 2025, note = "国务院补班"),

        // --- 清明节：4/4 ~ 4/6，共 3 天
        e(20182, "清明节", HolidayType.HOLIDAY, 2025),
        e(20183, "清明节", HolidayType.HOLIDAY, 2025),
        e(20184, "清明节", HolidayType.HOLIDAY, 2025),

        // --- 劳动节：5/1 ~ 5/5，共 5 天
        e(20209, "劳动节", HolidayType.HOLIDAY, 2025),
        e(20210, "劳动节", HolidayType.HOLIDAY, 2025),
        e(20211, "劳动节", HolidayType.HOLIDAY, 2025),
        e(20212, "劳动节", HolidayType.HOLIDAY, 2025),
        e(20213, "劳动节", HolidayType.HOLIDAY, 2025),
        // 劳动节调休：4/27（周日）上班
        e(20205, "劳动节前调休", HolidayType.WORKDAY, 2025, note = "国务院补班"),

        // --- 端午节：5/31 ~ 6/2，共 3 天
        e(20239, "端午节", HolidayType.HOLIDAY, 2025, note = "农历五月初五"),
        e(20240, "端午节", HolidayType.HOLIDAY, 2025),
        e(20241, "端午节", HolidayType.HOLIDAY, 2025),

        // --- 国庆节 + 中秋节：10/1 ~ 10/8，共 8 天
        e(20362, "国庆节", HolidayType.HOLIDAY, 2025),
        e(20363, "国庆节", HolidayType.HOLIDAY, 2025),
        e(20364, "国庆节", HolidayType.HOLIDAY, 2025),
        e(20365, "国庆节", HolidayType.HOLIDAY, 2025),
        e(20366, "国庆节", HolidayType.HOLIDAY, 2025),
        e(20367, "中秋节", HolidayType.HOLIDAY, 2025, note = "农历八月十五"),
        e(20368, "国庆节", HolidayType.HOLIDAY, 2025),
        e(20369, "国庆节", HolidayType.HOLIDAY, 2025),
        // 国庆调休：9/28（周日）、10/11（周六）上班
        e(20359, "国庆前调休", HolidayType.WORKDAY, 2025, note = "国务院补班"),
        e(20372, "国庆后调休", HolidayType.WORKDAY, 2025, note = "国务院补班"),

        // --- 传统节日（不避让，只展示）
        // Phase 31：日期**由农历库算**，不再手写死数字。
        // 手算农历月长（含大小月 / 闰月）极易差一天，而且错得很像对的。
        // 元宵：农历正月十五
        e(lunar(2025, 1, 15), "元宵节", HolidayType.OBSERVANCE, 2025, note = "农历正月十五"),
        // 七夕：农历七月初七
        e(lunar(2025, 7, 7), "七夕节", HolidayType.OBSERVANCE, 2025, note = "农历七月初七"),
        // 重阳：农历九月初九
        e(lunar(2025, 9, 9), "重阳节", HolidayType.OBSERVANCE, 2025, note = "农历九月初九"),
        // 腊八：农历腊月初八
        e(lunar(2025, 12, 8), "腊八节", HolidayType.OBSERVANCE, 2025, note = "农历腊月初八"),
        // 冬至（公历，按北京时间判定）
        e(solstice(2025), "冬至", HolidayType.OBSERVANCE, 2025),
    )

    // ──────────────────────────── 2026 ────────────────────────────
    //
    // 依据：国办发明电〔2025〕7号（2025-11-04）
    //   一、元旦：1月1日（周四）至3日（周六）放假调休，共3天。1月4日（周日）上班。
    //   二、春节：2月15日（农历腊月二十八、周日）至23日（农历正月初七、周一）
    //             放假调休，共9天。2月14日（周六）、2月28日（周六）上班。
    //   三、清明节：4月4日（周六）至6日（周一）放假，共3天。
    //   四、劳动节：5月1日（周五）至5日（周二）放假调休，共5天。5月9日（周六）上班。
    //   五、端午节：6月19日（周五）至21日（周日）放假，共3天。
    //   六、中秋节：9月25日（周五）至27日（周日）放假，共3天。
    //   七、国庆节：10月1日（周四）至7日（周三）放假调休，共7天。
    //             9月20日（周日）、10月10日（周六）上班。
    //
    // ⚠️ Phase 31 重点：春节是 **9 天**（2/15 ~ 2/23），
    // 不是修复前的 7 天（2/17 ~ 2/23）。
    // 2/15 = 腊月二十八，2/16 = 除夕，2/17 = 正月初一，…… 2/23 = 正月初七。

    private fun holidays2026(): List<HolidayEntity> = listOf(
        // --- 元旦：1/1 ~ 1/3，共 3 天
        e(20454, "元旦", HolidayType.HOLIDAY, 2026),
        e(20455, "元旦", HolidayType.HOLIDAY, 2026),
        e(20456, "元旦", HolidayType.HOLIDAY, 2026),
        // 元旦调休：1/4（周日）上班
        e(20457, "元旦调休", HolidayType.WORKDAY, 2026, note = "国务院补班"),

        // --- 春节：2/15（腊月廿八）~ 2/23（正月初七），共 9 天
        e(20499, "春节", HolidayType.HOLIDAY, 2026, note = "农历腊月二十八"),
        e(20500, "春节", HolidayType.HOLIDAY, 2026, note = "除夕"),
        e(20501, "春节", HolidayType.HOLIDAY, 2026, note = "农历正月初一"),
        e(20502, "春节", HolidayType.HOLIDAY, 2026),
        e(20503, "春节", HolidayType.HOLIDAY, 2026),
        e(20504, "春节", HolidayType.HOLIDAY, 2026),
        e(20505, "春节", HolidayType.HOLIDAY, 2026),
        e(20506, "春节", HolidayType.HOLIDAY, 2026),
        e(20507, "春节", HolidayType.HOLIDAY, 2026, note = "正月初七"),
        // 春节调休：2/14（周六）、2/28（周六）上班
        e(20498, "春节前调休", HolidayType.WORKDAY, 2026, note = "国务院补班"),
        e(20512, "春节后调休", HolidayType.WORKDAY, 2026, note = "国务院补班"),

        // --- 清明节：4/4 ~ 4/6，共 3 天
        e(20547, "清明节", HolidayType.HOLIDAY, 2026),
        e(20548, "清明节", HolidayType.HOLIDAY, 2026),
        e(20549, "清明节", HolidayType.HOLIDAY, 2026),

        // --- 劳动节：5/1 ~ 5/5，共 5 天
        e(20574, "劳动节", HolidayType.HOLIDAY, 2026),
        e(20575, "劳动节", HolidayType.HOLIDAY, 2026),
        e(20576, "劳动节", HolidayType.HOLIDAY, 2026),
        e(20577, "劳动节", HolidayType.HOLIDAY, 2026),
        e(20578, "劳动节", HolidayType.HOLIDAY, 2026),
        // 劳动节调休：5/9（周六）上班
        e(20582, "劳动节后调休", HolidayType.WORKDAY, 2026, note = "国务院补班"),

        // --- 端午节：6/19 ~ 6/21，共 3 天
        e(20623, "端午节", HolidayType.HOLIDAY, 2026, note = "农历五月初五"),
        e(20624, "端午节", HolidayType.HOLIDAY, 2026),
        e(20625, "端午节", HolidayType.HOLIDAY, 2026),

        // --- 中秋节：9/25 ~ 9/27，共 3 天
        e(20721, "中秋节", HolidayType.HOLIDAY, 2026, note = "农历八月十五"),
        e(20722, "中秋节", HolidayType.HOLIDAY, 2026),
        e(20723, "中秋节", HolidayType.HOLIDAY, 2026),

        // --- 国庆节：10/1 ~ 10/7，共 7 天
        e(20727, "国庆节", HolidayType.HOLIDAY, 2026),
        e(20728, "国庆节", HolidayType.HOLIDAY, 2026),
        e(20729, "国庆节", HolidayType.HOLIDAY, 2026),
        e(20730, "国庆节", HolidayType.HOLIDAY, 2026),
        e(20731, "国庆节", HolidayType.HOLIDAY, 2026),
        e(20732, "国庆节", HolidayType.HOLIDAY, 2026),
        e(20733, "国庆节", HolidayType.HOLIDAY, 2026),
        // 国庆调休：9/20（周日）、10/10（周六）上班
        e(20716, "国庆前调休", HolidayType.WORKDAY, 2026, note = "国务院补班"),
        e(20736, "国庆后调休", HolidayType.WORKDAY, 2026, note = "国务院补班"),

        // --- 传统节日（不避让，只展示）
        // Phase 31：日期**由农历库算**，不再手写死数字。
        // 元宵：农历正月十五
        e(lunar(2026, 1, 15), "元宵节", HolidayType.OBSERVANCE, 2026, note = "农历正月十五"),
        // 七夕：农历七月初七
        e(lunar(2026, 7, 7), "七夕节", HolidayType.OBSERVANCE, 2026, note = "农历七月初七"),
        // 重阳：农历九月初九
        e(lunar(2026, 9, 9), "重阳节", HolidayType.OBSERVANCE, 2026, note = "农历九月初九"),
        // 腊八：农历腊月初八
        e(lunar(2026, 12, 8), "腊八节", HolidayType.OBSERVANCE, 2026, note = "农历腊月初八"),
        // 冬至（公历，按北京时间判定）
        e(solstice(2026), "冬至", HolidayType.OBSERVANCE, 2026),
    )

    /** 构造一条 HolidayEntity 的小帮手 */
    private fun e(
        epochDay: Long,
        name: String,
        type: HolidayType,
        year: Int,
        note: String? = null,
    ) = HolidayEntity(
        id = 0L,
        dateEpochDay = epochDay,
        name = name,
        type = type,
        year = year,
        note = note,
    )

    /**
     * 农历 [month] 月 [day] 日在公历 [year] 年里是几号。
     *
     * Phase 31：传统节日日期**从农历库算**，不再手写死数字。
     * 详见 [com.example.personalassistant.core.lunar.LunarFestivalResolver]。
     */
    private fun lunar(year: Int, month: Int, day: Int): Long =
        com.example.personalassistant.core.lunar.LunarFestivalResolver.lunarDate(year, month, day)

    /** 冬至（公历，按北京时间判定） */
    private fun solstice(year: Int): Long =
        com.example.personalassistant.core.lunar.LunarFestivalResolver.winterSolstice(year)

    /** 数据覆盖年份范围 */
    val YEAR_RANGE: IntRange = 2025..2026
}
