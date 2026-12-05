package com.example.personalassistant.feature.timetable.domain.model

/**
 * 周次规则的**编码 / 解码 / 判定**工具
 *
 * ## 为什么要有它
 *
 * 课程表里「周次」用的是**规则串**（见 [Course.weeks] 与 [CourseSession.weeks]）：
 *
 * | 规则串 | 含义 |
 * |---|---|
 * | `""` / `null` | 全学期都上课 |
 * | `"1-16"` | 第 1 到 16 周都上课 |
 * | `"1,3,5"` | 第 1、3、5 周上课 |
 * | `"1-8,10-16"` | 第 1-8 周以及第 10-16 周上课 |
 *
 * 之前这个串只能**手打**（编辑页一个 `OutlinedTextField`），
 * 打错一个字符就是「这门课一整学期都不显示」，而且完全无从察觉。
 *
 * 改成弹窗选择之后，UI 内部需要频繁在「集合」和「规则串」之间来回换，
 * 这个转换**只能有一处实现** —— 两处各写一遍，早晚有一处把边界搞错
 * （比如 `encode` 写成 `"1,2,3,4,...16"` 而 `decode` 解析不出连续段）。
 *
 * ## 编码规则
 * - 集合为空 → `""`（= 全学期）
 * - 连续的一段 → `"起-止"`（长度 1 时只写一个数字）
 * - 多段之间用 `,` 连接
 *
 * 编码结果一定能被 [decode] 原样解回来（往返一致）。
 *
 * ## 放在 domain.model 而不是 domain.util
 *
 * 因为 [Course] 和 [CourseSession] 都要用它 —— 领域模型引用工具类会把依赖方向搞反。
 */
object WeeksRule {

    /**
     * 把「选中的周次集合」编码成规则串
     *
     * @param selected 选中的周次（1-based）；空集合 → 空串（= 全学期）
     * @return 规则串，可直接存进 `Course.weeks` / `CourseSession.weeks`
     *
     * 例：`{1,2,3,7,8,9}` → `"1-3,7-9"`；`{5}` → `"5"`；`{}` → `""`
     */
    fun encode(selected: Set<Int>): String {
        if (selected.isEmpty()) return ""
        val sorted = selected.filter { it > 0 }.sorted()
        if (sorted.isEmpty()) return ""

        val parts = mutableListOf<String>()
        var start = sorted.first()
        var previous = start

        for (week in sorted.drop(1)) {
            if (week == previous + 1) {
                previous = week
                continue
            }
            parts += if (start == previous) "$start" else "$start-$previous"
            start = week
            previous = week
        }
        parts += if (start == previous) "$start" else "$start-$previous"

        return parts.joinToString(",")
    }

    /**
     * 把规则串解成周次集合
     *
     * 与 [appliesToWeek] 的解析口径**保持一致** —— 那边怎么判，这里就怎么解，
     * 不会出现「UI 里显示第 3 周，但课表上第 3 周不显示」这种分裂。
     *
     * 解析不了的片段（空段、非数字、结束周 < 开始周）**整段丢弃**，不抛异常 ——
     * 用户手打错了不该让整个页面崩掉。
     *
     * @param text 规则串；空 / null → 空集合
     */
    fun decode(text: String?): Set<Int> {
        if (text.isNullOrBlank()) return emptySet()
        val result = sortedSetOf<Int>()
        text.split(',').forEach { rawPart ->
            val token = rawPart.trim()
            if (token.isEmpty()) return@forEach
            if (token.contains('-')) {
                val bounds = token.split('-')
                val from = bounds.getOrNull(0)?.trim()?.toIntOrNull() ?: return@forEach
                val to = bounds.getOrNull(1)?.trim()?.toIntOrNull() ?: return@forEach
                if (to >= from) {
                    for (week in from..to) result += week
                }
            } else {
                token.toIntOrNull()?.let { if (it > 0) result += it }
            }
        }
        return result
    }

    /**
     * 判断某个周次是否落在规则串里
     *
     * 这是**周次判定的唯一实现处** —— 课表渲染、日历、提醒、冲突检测全都走它，
     * 别在别处再写一遍解析。
     *
     * ## ⚠️ 单周 token 必须过滤掉 ≤ 0
     *
     * [decode] 与 [segmentsOf] 对单周 token 都用 `if (it > 0)`（周次从 1 起），
     * 这里以前是 `token.toIntOrNull() == weekNumber` —— **不过滤**。
     * 于是规则串 `"0"`：
     * - `appliesToWeek(0, "0")` = true → 课**会显示**（[CourseDaySessions] 用它）
     * - `segmentsOf("0")` = 空 → `overlap(...).isConflicting` = false → **不报冲突**
     *
     * 同一份规则串，「显示」与「判冲突」两套结论 —— 这类分裂极难排查。
     * 现在三处口径一致：单周 token 一律 `> 0`。
     *
     * ⚠️ 这里改的是**规则串里写 "0"** 的解析，不是 `clampWeekNumber` 的下界 ——
     * 「第 0 周 = 学期开始之前那一周」是刻意支持的语义，别动。
     *
     * @param weekNumber 第几周（1-based）
     * @param rule 规则串；null / 空串 = 全学期都算
     */
    fun appliesToWeek(weekNumber: Int, rule: String?): Boolean {
        if (rule.isNullOrBlank()) return true
        return rule.split(',').any { part ->
            val token = part.trim()
            if (token.contains('-')) {
                val bounds = token.split('-')
                val from = bounds.getOrNull(0)?.trim()?.toIntOrNull() ?: return@any false
                val to = bounds.getOrNull(1)?.trim()?.toIntOrNull() ?: return@any false
                weekNumber in from..to
            } else {
                // 与 [decode] / [segmentsOf] 对齐：单周 token 一律要求 > 0
                token.toIntOrNull()?.takeIf { it > 0 } == weekNumber
            }
        }
    }

    /**
     * 两份周次规则的**公共周次**（Phase 31 2.5）
     *
     * 冲突检测的**必要条件**：两份规则必须有公共周次才可能撞上。
     * 「1-8 周」和「9-16 周」一次都没同时上过 → 公共周次为空 → 不算冲突。
     *
     * ## 语义
     *
     * | a | b | 公共周次 |
     * |---|---|---|
     * | 全学期 | 全学期 | 全学期（无界） |
     * | 全学期 | `1-8` | `1-8` |
     * | `1-8` | `1-8,10-16` | `1-8` |
     * | `1-8` | `9-16` | 空（不冲突） |
     * | `1,3,5` | `3-7` | `3,5` |
     *
     * ⚠️ 解析口径与 [appliesToWeek] / [decode] **完全一致**：
     * 解析不了的片段整段丢弃（不抛异常），空 / null 规则 = 全学期。
     *
     * @param a 第一份规则串；null / 空串 = 全学期
     * @param b 第二份规则串；null / 空串 = 全学期
     */
    fun overlap(a: String?, b: String?): WeeksOverlap {
        val aIsAll = a.isNullOrBlank()
        val bIsAll = b.isNullOrBlank()
        // 两边都是全学期 → 交集是全学期（无界）
        if (aIsAll && bIsAll) return WeeksOverlap(wholeSemester = true)
        // 一边全学期 → 交集就是另一边
        if (aIsAll) return WeeksOverlap(segments = segmentsOf(b))
        if (bIsAll) return WeeksOverlap(segments = segmentsOf(a))
        val aSegments = segmentsOf(a)
        val bSegments = segmentsOf(b)
        val intersections = aSegments.flatMap { x ->
            bSegments.mapNotNull { y -> intersect(x, y) }
        }
        return WeeksOverlap(segments = mergeSegments(intersections))
    }

    /**
     * 把规则串拆成若干段**连续周**（升序）
     *
     * 与 [appliesToWeek] 同样的容错：解析不了的片段整段丢弃。
     * 空 / null 规则 → 空列表（调用方要先判「是不是全学期」）。
     */
    private fun segmentsOf(rule: String?): List<IntRange> {
        if (rule.isNullOrBlank()) return emptyList()
        val segments = mutableListOf<IntRange>()
        rule.split(',').forEach { rawPart ->
            val token = rawPart.trim()
            if (token.isEmpty()) return@forEach
            if (token.contains('-')) {
                val bounds = token.split('-')
                val from = bounds.getOrNull(0)?.trim()?.toIntOrNull() ?: return@forEach
                val to = bounds.getOrNull(1)?.trim()?.toIntOrNull() ?: return@forEach
                if (to >= from) segments += from..to
            } else {
                token.toIntOrNull()?.let { if (it > 0) segments += it..it }
            }
        }
        return segments.sortedBy { it.first }
    }

    /** 两段周次的交集（无交集 → null） */
    private fun intersect(x: IntRange, y: IntRange): IntRange? {
        val from = maxOf(x.first, y.first)
        val to = minOf(x.last, y.last)
        return if (from <= to) from..to else null
    }

    /** 把若干段合并成**互不重叠且不相邻**的段（1-3 与 4-6 → 1-6） */
    private fun mergeSegments(ranges: List<IntRange>): List<IntRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.sortedBy { it.first }
        val merged = mutableListOf<IntRange>()
        var current = sorted.first()
        for (range in sorted.drop(1)) {
            if (range.first <= current.last + 1) {
                current = current.first..maxOf(current.last, range.last)
            } else {
                merged += current
                current = range
            }
        }
        merged += current
        return merged
    }

    /** 全部周次（1..maxWeek）—— 对应弹窗里的「全选」 */
    fun all(maxWeek: Int): Set<Int> = (1..maxWeek.coerceAtLeast(0)).toSet()

    /** 单周（奇数周）—— 对应弹窗里的「单周」 */
    fun odd(maxWeek: Int): Set<Int> = (1..maxWeek.coerceAtLeast(0)).filter { it % 2 == 1 }.toSet()

    /** 双周（偶数周）—— 对应弹窗里的「双周」 */
    fun even(maxWeek: Int): Set<Int> = (1..maxWeek.coerceAtLeast(0)).filter { it % 2 == 0 }.toSet()

    /**
     * 判断某个周次集合是否「覆盖全周数」
     *
     * 用于弹窗里「全选」高亮态的反查：
     * 用户手动点格子凑出 1..N 时，「全选」也应该亮着。
     */
    fun coversAll(selected: Set<Int>, maxWeek: Int): Boolean =
        maxWeek > 0 && selected.size == maxWeek && selected.min() == 1 && selected.max() == maxWeek
}
