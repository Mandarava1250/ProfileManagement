package com.example.personalassistant.feature.habit.domain.model

/**
 * Phase 23：习惯统计（聚合输出）
 *
 * - [streak]：连续打卡的周期数（天 / 周，见 [streakUnit]）
 * - [longestStreak]：历史最长连续纪录（**打卡口径**，单位恒为天）
 * - [monthCells]：月度打卡表（每一天一格）
 * - [heatmapWeeks]：年度热力图（按周切分，每格一天）
 */
data class HabitStats(
    val habit: Habit,
    /**
     * 当前连续（**打卡口径**：当天有打卡记录且 count > 0 就算一天）。
     *
     * Phase 30：之前这里数的是「连续**达成目标**的天数」，现在统一成打卡口径 ——
     * 「连续」回答的是「有没有断过」，判据是「这一天来没来」，不是「够不够努力」。
     * 「够不够目标」由 [todayMet] 和月度打卡表的达成色承载。
     *
     * 每周目标习惯的单位是**周**（每周至少有一天打卡算一周连续，见 [streakUnit]）。
     */
    val streak: Int,
    val streakUnit: StreakUnit,
    /**
     * 历史最长连续纪录（打卡口径：当天有打卡记录且 count > 0 就算一天）。
     *
     * 跟 [streak] **同判据**（都是打卡口径），区别只在：
     * - [streak] 是「现在这一段」，从今天/本周往回数
     * - 这里是最长的一段，跨全部历史
     *
     * 单位恒为「天」：每周 N 次的习惯，打卡粒度仍然是天，
     * 所以每周目标习惯的 [streak] 是周数、这里是天数 —— 判据相同，单位不同。
     */
    val longestStreak: Int,
    /** 今天已累计次数 */
    val todayCount: Int,
    /** 今天是否达成目标（**达标口径** —— count ≥ targetCount） */
    val todayMet: Boolean,
    val monthCells: List<HabitDayCell>,
    val heatmapWeeks: List<HabitHeatmapWeek>,
)

/**
 * 连续打卡的计数单位（由习惯的**目标类型**决定，与口径无关）
 *
 * - 每日目标习惯 → 单位是天（连续打卡的天数）
 * - 每周目标习惯 → 单位是周（连续「每周至少有一天打卡」的周数）
 */
enum class StreakUnit {
    /** 每日目标 → 单位是天 */
    DAY,

    /** 每周目标 → 单位是周 */
    WEEK,
}

/**
 * 月度打卡表的一格
 *
 * @param date 当天 00:00 的毫秒时间戳
 * @param count 当天累计次数
 * @param isMet 当天（每周目标时是「所在周」）是否达成目标
 */
data class HabitDayCell(
    val date: Long,
    val count: Int,
    val isMet: Boolean,
)

/**
 * 年度热力图的一格
 *
 * @param level 色阶：0 = 没打卡，1~3 = 部分完成，4 = 达成目标
 */
data class HabitHeatmapCell(
    val date: Long,
    val count: Int,
    val level: Int,
)

/**
 * 年度热力图的一周（周一起算，固定 7 格）
 *
 * @param weekStart 本周周一 00:00 的毫秒时间戳
 */
data class HabitHeatmapWeek(
    val weekStart: Long,
    val cells: List<HabitHeatmapCell>,
)
