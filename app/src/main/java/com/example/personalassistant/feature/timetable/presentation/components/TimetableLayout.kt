package com.example.personalassistant.feature.timetable.presentation.components

/**
 * 周网格的纵向布局算式。
 *
 * 抽成纯函数是为了让它能被 JVM 单测直接覆盖 —— Compose 的 Modifier 链要在
 * instrumented test 里才能量到真实尺寸，而这里的算式才是 bug 的真正来源。
 *
 * ## 这个函数存在的理由（Phase 26 修的存量 bug）
 *
 * 原来的写法是：
 * ```kotlin
 * Box(
 *     modifier = Modifier
 *         .height(heightDp)
 *         .padding(top = topDp)   // ← 这里
 * )
 * ```
 *
 * Modifier 从外到内依次作用：`.height(h)` 先把高度定死成 h，紧接着的
 * `.padding(top = t)` 是在这 h **内部**再扣掉 t 像素 —— 子内容拿到的可用高度
 * 变成 `h - t`。排在后面的课（t 大）高度被压到 ≤ 0，整门课在 App 里根本画不出来。
 *
 * 现在改成 `.offset(y = topDp)`：offset 不参与测量，只平移绘制位置，
 * 尺寸仍然是 heightDp。**位置和尺寸必须分开算** —— 这就是下面这个函数存在的意义。
 */
data class CourseSlot(
    /** 距网格顶部的偏移（dp） */
    val topDp: Float,
    /** 课程自身的高度（dp） */
    val heightDp: Float,
)

/** 课程块内可展示的信息层级；由实际列宽、块高和后端视图能力共同决定。 */
enum class TimetableBlockMetaMode { NONE, COMBINED, SEPARATE }

data class TimetableBlockPresentation(
    val titleMaxLines: Int,
    val metaMode: TimetableBlockMetaMode,
)

fun timetableBlockPresentation(
    columnWidthDp: Float,
    heightDp: Float,
    allowMeta: Boolean,
): TimetableBlockPresentation {
    if (columnWidthDp < 20f || heightDp < 18f) {
        return TimetableBlockPresentation(0, TimetableBlockMetaMode.NONE)
    }
    if (allowMeta && columnWidthDp >= 72f && heightDp >= 44f) {
        return if (heightDp >= 76f) {
            TimetableBlockPresentation(2, TimetableBlockMetaMode.SEPARATE)
        } else {
            TimetableBlockPresentation(1, TimetableBlockMetaMode.COMBINED)
        }
    }
    val titleLines = if (columnWidthDp >= 40f && heightDp >= 40f) 2 else 1
    return TimetableBlockPresentation(titleLines, TimetableBlockMetaMode.NONE)
}

/**
 * 计算一门课在周网格里的位置与高度。
 *
 * @param startTime 开始时刻（当天分钟数）
 * @param endTime 结束时刻（当天分钟数）
 * @param firstStart 网格第一行的开始时刻（当天分钟数）
 * @param minuteHeightDp 每分钟占多少 dp
 */
fun courseSlot(
    startTime: Int,
    endTime: Int,
    firstStart: Int,
    minuteHeightDp: Float,
): CourseSlot {
    val top = (startTime - firstStart).coerceAtLeast(0) * minuteHeightDp
    val height = (endTime - startTime) * minuteHeightDp
    return CourseSlot(topDp = top, heightDp = height)
}

/**
 * 一节课在网格里的时间区间（纯算式只关心这两个数）。
 *
 * 为什么不直接用 UI 层的课时对象：
 * 宽度分摊是一个**纯算式**，只需要知道每个块的起止时刻，
 * 不需要课、教师、颜色、停课标志任何东西。
 */
data class SlotInterval(
    /** 开始时刻（当天分钟数） */
    val startTime: Int,
    /** 结束时刻（当天分钟数） */
    val endTime: Int,
)

/**
 * 一个块在同一天里的**横向分栏**结果。
 *
 * @param index 它在所在分组里占第几栏（从 0 开始）
 * @param total 所在分组的总栏数（即要分成多少栏）
 */
data class SlotColumn(
    val index: Int,
    val total: Int,
) {
    /** 它占总宽的比例（1/total） */
    val widthFraction: Float get() = 1f / total
}

/**
 * 算出同一天里每个块应该占多宽、停在哪一栏。
 *
 * ## 解决的问题
 *
 * 网格里每个块原来都是 `.fillMaxWidth()` **满宽**绘制的 ——
 * 同时段完全重叠的两门课，后画的完全盖住先画的，
 * 被盖的那个块**点不到**（用户以为课表里没这门课）。
 *
 * ## 算法
 *
 * 两步：
 *
 * 1. **分组**：按开始时刻排序，时间区间相交的块归为一组（连通分量）。
 *    不交的块各自一组 —— 它们不需要拆宽。
 * 2. **分栏**：组内用泳道赋值（每个块放进第一条已经结束的泳道），
 *    总栏数取**组内并发峰值**。
 *
 * 例：A(8:00-9:00) 、 B(8:30-9:30) 、 C(9:15-10:00)
 * - 三个在同一组（B 把 A 和 C 连了起来）
 * - 峰值并发 = 2（不是 3）—— A 和 C 并不同时开课
 * - 泳道：A → 0，B → 1，C → 0（C 开始时 A 已结束）
 * - 所以 A 占左半、B 占右半、C 也占左半
 *
 * @param intervals 同一天的所有块的时间区间
 * @return 与 [intervals] 同序的分栏结果
 */
fun assignSlotColumns(intervals: List<SlotInterval>): List<SlotColumn> {
    if (intervals.isEmpty()) return emptyList()

    // ① 分组：相交的块归为一组
    val order = intervals.indices.sortedBy { intervals[it].startTime }
    val clusterOf = IntArray(intervals.size)
    var cluster = 0
    var clusterMaxEnd = Int.MIN_VALUE
    for (i in order) {
        val iv = intervals[i]
        if (clusterMaxEnd <= iv.startTime) {
            // 上一组的最后一个块已结束 → 开新组
            cluster += 1
            clusterMaxEnd = iv.endTime
        } else {
            clusterMaxEnd = maxOf(clusterMaxEnd, iv.endTime)
        }
        clusterOf[i] = cluster
    }

    // ② 分栏：组内泳道赋值 + 峰值并发决定总栏数
    val indexOf = IntArray(intervals.size)
    val totalOf = IntArray(intervals.size)
    for (c in 1..cluster) {
        val members = order.filter { clusterOf[it] == c }
        val laneEnds = mutableListOf<Int>()
        val laneOf = HashMap<Int, Int>()
        for (m in members) {
            val iv = intervals[m]
            val free = laneEnds.indexOfFirst { it <= iv.startTime }
            val lane = if (free < 0) {
                laneEnds.add(iv.endTime)
                laneEnds.size - 1
            } else {
                laneEnds[free] = iv.endTime
                free
            }
            laneOf[m] = lane
        }
        val peak = peakConcurrency(members.map { intervals[it] })
        for (m in members) {
            indexOf[m] = laneOf[m] ?: 0
            totalOf[m] = peak
        }
    }

    return intervals.indices.map { SlotColumn(indexOf[it], totalOf[it]) }
}

/**
 * 同时开课的块最多有多少个。
 *
 * 半开区间语义：一个块在 [start, end) 内占位 ——
 * A(8-9) 与 B(9-10) **不重叠**（B 开始时 A 已结束），
 * 所以同一时刻的事件量要先减后加。
 */
private fun peakConcurrency(intervals: List<SlotInterval>): Int {
    if (intervals.isEmpty()) return 1
    val events = ArrayList<Pair<Int, Int>>(intervals.size * 2)
    intervals.forEach {
        events += (it.startTime to 1)
        events += (it.endTime to -1)
    }
    // 同一时刻：-1 排在 +1 前面（半开区间）
    events.sortWith(compareBy({ it.first }, { it.second }))
    var cur = 0
    var peak = 0
    for ((_, delta) in events) {
        cur += delta
        if (cur > peak) peak = cur
    }
    return peak.coerceAtLeast(1)
}
