package com.example.personalassistant.feature.timetable.domain

/**
 * Phase 30 P6.4：「课程 → 日历事件」生成结果（**端口口径**）
 *
 * ⚠️ 这个类型**故意**定义在课表侧，而不是复用日历侧的那个：
 * 端口的入参出参都必须是「调用方认识、调用方用得上」的东西。
 * 日历侧的结果类型带着 `Event` 的语义，课表侧不认识它 —— 复用就等于把日历拖进课表。
 *
 * @param created 新建的事件数
 * @param skipped 因为「已存在」而跳过的数（增量模式下才有意义）
 * @param overwritten 覆盖模式下被替换掉的旧事件数
 */
data class CourseEventGenerationResult(
    val created: Int = 0,
    val skipped: Int = 0,
    val overwritten: Int = 0,
)

/**
 * Phase 30 P6.4：课表侧「把课生成成日历事件」的**端口**
 *
 * ## 为什么要有这一层
 *
 * 课表要提供「一键把课写进日历」这个功能，但**日历事件是日历的东西**。
 * 如果 `TimetableViewModel` 直接依赖日历的 UseCase，就成了 **timetable → calendar** ——
 * 而项目里其它所有跨 feature 的依赖都是 **calendar → timetable**
 * （日历要显示课表上的课，得读课表）。
 * 两个方向都有就是环。
 *
 * 这条原则写在本项目的 [com.example.personalassistant.core.academic.SemesterDateResolver] 类注释里。
 *
 * ## 端口（Ports & Adapters）
 *
 * 端口定义在**使用方**（课表），实现放在**提供方**（日历），绑定也放在提供方。
 * 于是依赖方向永远是 calendar → timetable —— 跟项目里已有的方向一致，不多不少。
 *
 * - 端口： [CourseEventGenerator]（本文件，课表侧）
 * - 实现：`com.example.personalassistant.feature.calendar.data.CalendarCourseEventGenerator`（日历侧）
 * - 绑定：`com.example.personalassistant.feature.calendar.di.CalendarModule`（日历侧）
 *
 * ## 端口有多窄
 *
 * 只有两个入参、三个出参，**不漏任何日历侧的类型**：
 * - 入参：学期名（String）+ 要不要覆盖（Boolean）
 * - 出参：三个计数
 *
 * 课表侧不需要知道「事件长什么样」「幂等键怎么算」「写到哪张表」——
 * 那是日历侧的事。
 */
interface CourseEventGenerator {

    /**
     * 把某个学期的课生成成日历事件
     *
     * @param semester 学期名；**null = 当前学期**
     * @param overwrite true = 覆盖模式（先删掉这些课已有的事件再重建）；
     *   false = 增量模式（已存在的跳过，只补新的）
     */
    suspend fun generate(semester: String?, overwrite: Boolean): CourseEventGenerationResult
}
