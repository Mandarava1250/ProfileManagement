package com.example.personalassistant.feature.timetable.domain.model

/**
 * 两份周次规则的**公共部分**（Phase 31 2.5：口径统一）
 *
 * ## 它解决什么问题
 *
 * 冲突检测以前只看「时间有没有撞」，不看「周次有没有撞」——
 * 于是「高数 1-8 周」和「英语 9-16 周」被判成每周都冲突，
 * 而这两门课其实**一次都没同时上过**。
 *
 * 周次相交是冲突的**必要条件**：两份规则必须有公共周次才可能撞上。
 * 这个类型就是那份「公共周次」的载体。
 *
 * ## 为什么不能直接用 `Set<Int>`
 *
 * 「全学期」（null / 空串）表示的是**无限**周次 —— 用集合表示就得凭空定个上界
 * （学期总周数？20？），而这个上界会随学期设置变化，判定结果就会飘。
 * 所以这里用两种状态表达：
 * - [wholeSemester] = true → 交集是「全学期」（无界）
 * - [segments] 非空 → 交集是若干段**有限**的连续周
 *
 * @param segments 相交的连续周段（升序、互不重叠且不相邻）
 * @param wholeSemester true = 交集是「全学期」（至少一方是全学期规则，且另一方也是）
 */
data class WeeksOverlap(
    val segments: List<IntRange> = emptyList(),
    val wholeSemester: Boolean = false,
) {
    /** 两边有没有公共周次（= 冲突的必要条件成立） */
    val isConflicting: Boolean get() = wholeSemester || segments.isNotEmpty()

    /** 某个具体周次落在交集里吗 */
    fun appliesToWeek(week: Int): Boolean =
        wholeSemester || segments.any { week in it }

    /**
     * 给人看的描述（UI 直接用）
     *
     * - 全学期 → 「全学期」
     * - 1-8 + 10-16 → 「1-8、10-16 周」
     * - 单周 9 → 「9 周」
     * - 无交集 → 「无重叠周次」
     */
    fun describe(): String = when {
        wholeSemester -> "全学期"
        segments.isEmpty() -> "无重叠周次"
        else -> segments.joinToString("、") { seg ->
            if (seg.first == seg.last) "${seg.first}" else "${seg.first}-${seg.last}"
        } + " 周"
    }
}
