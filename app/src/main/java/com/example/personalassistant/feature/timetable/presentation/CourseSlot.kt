package com.example.personalassistant.feature.timetable.presentation

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import com.example.personalassistant.feature.timetable.domain.util.CourseDaySessions
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 课表上要画的一个块 = 一门课的一个课时
 *
 * ## 为什么是「课时」而不是「课程」
 *
 * 改造前：一门课 = 一个上课时段（星期几 + 起止时间都长在课程身上）→ 课表上一门课画一个块。
 * 改造后（Phase 28）：一门课 = 课程本体 + N 个 [CourseSession]
 * （例：高等数学每周一 1-2 节、周三 3-4 节、周五 5-6 节），
 * 课表上**每个课时各占一块**。
 *
 * 同一门课的多个块用**同一个课程色**（取 [course] 的颜色），
 * 用户一眼能看出「这几个块是同一门课」——
 * 这是「一门课多课时」在视觉上唯一可靠的线索（块之间并不相连）。
 *
 * ## 点击行为
 *
 * 点任意一块都进**整门课**的编辑页（路由靠 [course] 的 id），
 * 而不是「只改这个课时」—— 那是批次 C（课程编辑页）的范围。
 *
 * @param course 这块属于哪门课
 * @param session 这块对应哪个课时（决定画在哪、画多高）
 * @param status 这块当前的例外状态（正常 / 已停课 / 已改期）
 * @param movedToDate 改期后的**目标日期**（epoch millis）
 * @param date 这块所在的**具体日期**（Phase 31 3.1）
 * @param exceptionId 管着这块的**例外记录 id**（Phase 31 3.1）；没有例外 → null
 * @param exceptionAnchorDate 例外**锚在哪一天**（Phase 31 3.1）
 */
data class CourseSlot(
    val course: Course,
    val session: CourseSession,
    val status: CourseSlotStatus = CourseSlotStatus.NORMAL,
    /**
     * 改期后的目标日期（epoch millis）。
     *
     * ## 口径
     *
     * - **原日期**那一块（被挪走的那天）：= 挪去了哪天 → UI 画「已改期至 11/6」
     * - **新日期**那一块（挪过去的那天）：= `null` → UI 画「已改期」
     * - 停课：`null`
     *
     * 靠「非空 = 原日期的块」区分两种改期块 ——
     * 网格和时间线不需要知道自己站在哪一天，就能画出对的标注。
     */
    val movedToDate: Long? = null,
    /**
     * 这块所在的**具体日期**（Phase 31 3.1）
     *
     * ## 为什么必须带
     *
     * 例外是按**日期**定义的（「2026-11-04 这门课停课」），而课表是按**周次**渲染的。
     * 没有这个字段，UI 就没法把「用户长按的这一块」翻译成「要给哪一天记例外」。
     *
     * ⚠️ **不能用 `session.dayOfWeek` 反推**：课表一格是 60dp 宽，
     * 7 天 = 420dp，屏幕只看得到 4 天多 —— 而「这一周」的日期取决于
     * **学期开始日 + 当前周次**，不是「本周一」。用户翻到第 5 周时，
     * 按自然周推出来的日期是错的。
     *
     * 没有学期（`semesterStartDate == null`）时这一项为 null —— 那时本来
     * 就没有「具体日期」，例外也无从谈起。
     */
    val date: LocalDate? = null,
    /**
     * 管着这块的**例外记录 id**；这块没有例外 → null（Phase 31 3.1）
     *
     * 「取消例外」要删的是**行**，光有日期还得再查一遍库才能拿到 id。
     * 这里把 id 直接带在块上，菜单点「取消例外」时直接就能删。
     */
    val exceptionId: Long? = null,
    /**
     * 例外**锚在哪一天**（Phase 31 3.1）
     *
     * ## 三种块各自的锚
     *
     * - 正常块：= 自己的 [date]（还没有例外，将来记的时候锚在这一天）
     * - 幽灵块（停课 / 被挪走的原日期块）：= 自己的 [date]（例外就锚在这一天）
     * - 挪过来的块：= **原定日期**（例外锚在原定日期，不是它显示的那天）
     *
     * 最后一种最关键：用户在「周五」看到那节「已改期」的课，
     * 要撤销的是「周三那条记录」，锚要是周五就删错行 / 改错行。
     */
    val exceptionAnchorDate: LocalDate? = null,
)

/**
 * 一块课的状态（Phase 30 P6.3）
 *
 * ## 为什么停课的块**仍然要画出来**
 *
 * 日历那边停课的课直接消失（「那天没安排」），但课表不行：
 * 课表是「每周重复的规则」，用户要看得见「这周三这节被停了」，
 * 否则他只会觉得课表漏了一节课 —— 反而会去查是不是 App 出 bug 了。
 *
 * 所以停课的块画成**灰条 + 划线**：位置还在，只是告诉你那天不上。
 */
enum class CourseSlotStatus {
    /** 正常上课 */
    NORMAL,

    /** 已停课（那天不上）—— 网格里画成灰条 + 划线 */
    SUSPENDED,

    /**
     * 已改期
     *
     * 两种形态共用这一个状态，靠 [CourseSlot.movedToDate] 区分：
     * - 原日期那块（`movedToDate` 非空）：那天已经不上，标「已改期至 X」
     * - 新日期那块（`movedToDate` 为 null）：挪过来的那节，标「已改期」
     */
    MOVED,
}

/**
 * 这一块在界面上要标的文字（null = 正常，不用标）
 *
 * 网格和时间线共用 —— 两边对「这块怎么了」的说法必须一致，
 * 否则用户在网格看到「已改期」、在时间线看到「已停课」就懵了。
 *
 * @see CourseSlot.movedToDate
 */
fun CourseSlot.statusLabel(): String? = when (status) {
    CourseSlotStatus.NORMAL -> null
    CourseSlotStatus.SUSPENDED -> "已停课"
    // movedToDate 非空 = 原日期那块（标出挪去了哪天）；为 null = 挪过来的那块
    CourseSlotStatus.MOVED -> movedToDate?.let { "已改期至 ${formatShortDate(it)}" } ?: "已改期"
}

/** 「2026-11-06」→「11/6」—— 网格里只有 60dp 宽，长日期放不下 */
private fun formatShortDate(millis: Long): String =
    SemesterDateResolver.toLocalDate(millis).format(SHORT_DATE_FORMATTER)

private val SHORT_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M/d", Locale.CHINA)

/**
 * 把课程列表摊平成课时块（Phase 28 P5）
 *
 * - 再把每门课摊平成它的各个课时（[Course.effectiveSessions]）
 *   —— 没有课时记录的老数据由 `effectiveSessions` 用主时段镜像兜底出一个课时，
 *   所以**一门课至少占一块**，不会从课表上凭空消失
 * - 排序：先按星期的星期几，再按开始时间
 *
 * ## Phase 29：周次过滤落到**课时**粒度
 *
 * 同一门课的不同上课时段可能不是每周都上 ——
 * 课时的 `weeks` 优先，没有自己的周次才回落课程级的。
 *
 * 所以这里是「先摊平成课时，再按每个课时自己的周次过滤」——
 * 整门课一起过滤的话，「周一 1-4 周 + 周三 5-16 周」这种课在第 5 周会整门都不显示，
 * 而周三那节其实是要上的。
 *
 * ## Phase 30 P6.3：叠加停课 / 改期
 *
 * 例外是按**具体日期**定义的（「2026-11-04 这门课停课」），而课表是按**周次**渲染的。
 * 中间缺一次换算：`学期开始日 + (weekNumber - 1) 周 + 星期几` → 具体日期。
 * 这就是 [semesterStartDate] 的用处 —— 它由 [SemesterDateResolver.dateOfWeekday] 换算。
 *
 * ⚠️ **没有学期就没有日期** —— [semesterStartDate] 为 null 时**不应用例外**，
 * 保持改造前的行为（老数据 / 没建学期的用户看不到任何调课）。
 *
 * ## 「实际上要上的课」和「幽灵块」是两块不同的东西
 *
 * - **实际上要上的课**（①）：周次规则 + 停课 / 改期都算上，由 [CourseDaySessions] 判定。
 *   挪来的那节跟当天原有的课**并存**。
 * - **幽灵块**（②）：那天本来有、但被例外拿掉的课 —— 停课 / 被挪走的，**画成灰条**。
 *   日历那边不画这个（那天就是没安排），课表要画（用户要看得见「这节被停了」）。
 *
 * 抽成顶层函数是为了能直接写 JVM 单测（渲染层的 Compose 代码测不了）。
 */
fun List<Course>.toCourseSlots(
    weekNumber: Int,
    semesterStartDate: LocalDate? = null,
    exceptions: List<CourseSessionException> = emptyList(),
): List<CourseSlot> {
    // 没有学期 → 没有「具体日期」→ 例外无从谈起 → 保持原有行为
    if (semesterStartDate == null) {
        return flatMap { course ->
            course.effectiveSessions
                .filter { WeeksRule.appliesToWeek(weekNumber, it.resolvedWeeks(course.weeks)) }
                .map { session -> CourseSlot(course, session) }
        }
            .sortedWith(compareBy({ it.session.dayOfWeek }, { it.session.startTime }))
    }

    // 本周七天（学期开始日 + (weekNumber - 1) 周 + 星期几）
    //
    // ⚠️ 不能拿「本周周一」推算 —— 用户手动翻到第 5 周时，本周周一是不变的。
    // 只有「学期开始日 + 周次」这一条路能算出**当前显示的这一周**的真实日期。
    val weekDates = (1..7).map {
        SemesterDateResolver.dateOfWeekday(weekNumber, it, semesterStartDate)
    }

    val slots = mutableListOf<CourseSlot>()
    for (course in this) {
        val myExceptions = exceptions.filter { it.courseId == course.id }
        for (date in weekDates) {
            // ===== ① 这天实际上要上的课 =====
            //
            // 判定全部交给 [CourseDaySessions]（它转调唯一的真源
            // [com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier]）：
            // - 停课 / 被挪走的那天 → 这门课没有课时
            // - 挪来的那节 **跟当天原有的课并存**（高数周一/三/五，把周三那节挪到周五
            //   → 周五有两节：周五原生那节 + 挪来那节）
            for (item in CourseDaySessions.resolve(course, date, weekNumber, myExceptions, semesterStartDate)) {
                val session = if (item.movedIn) {
                    // 挪来的课：星期几 / 时段都要换成**目标日期**的 ——
                    // 网格按 `session.dayOfWeek` 分列，不换就落到原日期那一列去了
                    item.session.copy(
                        dayOfWeek = date.dayOfWeek.value,
                        startTime = item.startTime,
                        endTime = item.endTime,
                    )
                } else {
                    item.session
                }
                slots += CourseSlot(
                    course = course,
                    session = session,
                    // 挪来的课就是被改期的那一节 —— 标 MOVED
                    status = if (item.movedIn) CourseSlotStatus.MOVED else CourseSlotStatus.NORMAL,
                    // 它已经在目标日期上了 → 没有「还要挪去哪」
                    movedToDate = null,
                    // Phase 31 3.1：这块画在**这一天**
                    date = date,
                    // 挪来的那节由哪条例外带来的 —— 菜单「取消例外」要的就是这个 id
                    exceptionId = item.sourceExceptionId,
                    // 例外锚在**原定日期**（不是它显示的这天）
                    exceptionAnchorDate = item.sourceDate ?: date,
                )
            }

            // ===== ② 「幽灵块」：这天这门课被停课 / 被挪走了 =====
            //
            // ① 里 resolve 出来的是「实际上要上的课」——被停课 / 被挪走的那天是空的。
            // 但课表要**看得见**这件事，所以这里把原来的块再画一个（带状态）。
            //
            // ⚠️ 这不是「补回」—— ① 已经包含了挪来的那节，
            // 这里补的是**那天本来就有、但被例外拿掉的那节**，状态是灰条 / 已改期。
            //
            // Phase 31 2.5：**全量处理**这天的所有例外（不只是第一条）。
            // 数据库唯一索引 `(courseId, date)` 保证正常情况下一天一条，
            // 但内存里的例外列表（备份导入 / 测试构造）可能有多条 —— 只认第一条会漏。
            val dayExceptions = myExceptions.filter {
                it.date == SemesterDateResolver.toStartOfDayMillis(date)
            }
            if (dayExceptions.isEmpty()) continue
            // 同日改期（只改了时间、没改日子）：位置没变 ——
            // ① 已经画了挪过去的那一节，这里再画一个就重复了
            val sameDayMoved = dayExceptions.any { ex ->
                ex.type == CourseSessionExceptionType.MOVED &&
                    ex.movedToDate?.let { SemesterDateResolver.toLocalDate(it) } == date
            }
            if (sameDayMoved) continue

            // 停课优先于改期（两者同时存在是矛盾数据，停课更「狠」）
            //
            // ⚠️ Phase 31 3.1：这里要拿到**例外的对象**（不只是布尔值）——
            // 菜单「取消例外」要的是它的**行 id**，「改期到别的日子」要的是它锚在哪天。
            val suspendedEx = dayExceptions.firstOrNull { it.type == CourseSessionExceptionType.SUSPENDED }
            val movedEx = dayExceptions.firstOrNull { it.type == CourseSessionExceptionType.MOVED }
            val suspended = suspendedEx != null
            val movedTarget = movedEx?.movedToDate
            // 管着这块的例外（停课优先 —— 两者同时存在时按停课渲染）
            val governingEx = suspendedEx ?: movedEx

            for (session in course.effectiveSessions) {
                if (session.dayOfWeek != date.dayOfWeek.value) continue
                if (!WeeksRule.appliesToWeek(weekNumber, session.resolvedWeeks(course.weeks))) continue
                slots += CourseSlot(
                    course = course,
                    session = session,
                    status = if (suspended) {
                        CourseSlotStatus.SUSPENDED
                    } else {
                        CourseSlotStatus.MOVED
                    },
                    // 改期 → 挪去了哪天；停课 → 没有目标日期
                    movedToDate = if (suspended) null else movedTarget,
                    // Phase 31 3.1：幽灵块画在**这一天**（也就是例外锚定的那天）
                    date = date,
                    // 管着这块的例外行 id —— 菜单「取消例外」直接拿它去删
                    exceptionId = governingEx?.id,
                    // 例外就锚在这一天
                    exceptionAnchorDate = governingEx?.let { SemesterDateResolver.toLocalDate(it.date) } ?: date,
                )
            }
        }
    }
    return slots.sortedWith(compareBy({ it.session.dayOfWeek }, { it.session.startTime }))
}
