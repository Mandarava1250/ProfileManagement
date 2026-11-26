package com.example.personalassistant.service.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import com.example.personalassistant.feature.timetable.domain.model.resolvedLocation
import com.example.personalassistant.feature.timetable.domain.model.resolvedTeacher
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier
import com.example.personalassistant.feature.timetable.domain.util.ResolvedCourseSession
import com.example.personalassistant.navigation.DeepLinks
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/**
 * 课程提醒调度器
 *
 *  - 使用 AlarmManager.setExactAndAllowWhileIdle 触发精确闹钟
 *  - 每门课程触发前 N 分钟提醒，N 由 Course.reminderMinutes 决定
 *  - 触发后由 CourseReminderReceiver 接收并发送通知
 *  - WeekFilter：course.appliesToWeek(weekNumber) 在目标周成立才调度
 *
 * 简化策略：
 *  - 仅调度"从今天起到学期结束"内"下一周"的有效课程事件
 *  - 应用启动 / 课程增删改后调用 rescheduleAll 重建闹钟
 *
 * ## Phase 28 P6：一门课多个课时 → 每个课时一个闹钟
 *
 * 以前标识只含 `courseId + dayOfWeek`，同门课同一天两个课时会**互相覆盖**：
 * 一个闹钟顶掉另一个（PendingIntent 的 requestCode / data 相同 = 同一个闹钟），
 * 通知也会撞 id（后一条把前一条顶掉）。
 *
 * ## Phase 30 P6.2：槽位语义换成 `course_sessions.sortOrder`
 *
 * 槽位（slot）以前装的是「当天第几个课时」—— **它会随课表变化而移位**：
 * 删掉当天第一个课时，后面课时的序号全部前移 → `cancelAll` 对不上闹钟 →
 * 旧闹钟取消不掉 → 用户收到一节已经删掉的课的通知。
 *
 * 现在槽位装的是课时的 `sortOrder`（课程内的显示序号）—— 同一份课表内稳定。
 *
 * ### ⚠️ 但 `sortOrder` 也**不是**跨修改稳定的
 *
 * `upsertCourseWithSessions` 是「全删再全插」，保存课程时 `sortOrder` 会被
 * **重新编号**（0,1,2…）。所以「删掉中间一节课」之后，剩下课时的 `sortOrder`
 * 照样会移位。
 *
 * 因此本类**不**依赖「取消时能算出跟当初一样的槽位」这个前提 ——
 * [cancelAll] 采取的是**全量遍历**：把该门课在该日期下的**所有**槽位
 * （0..[SESSION_SLOTS]-1）都取消一遍。
 *
 * 这一招同时解决三件事：
 * 1. 课表改过之后的旧闹钟 → 一定被清掉（不会误响）
 * 2. 升级前用旧编码（「当天第几个课时」）排下的闹钟 → 也被清掉（**兼容老版本**）
 * 3. 改期挪到新日期的闹钟 → 新日期也在覆盖范围内
 *
 * 代价是取消次数变多（每门课每天 32 次），但 `AlarmManager.cancel` 不写盘，
 * 这个量级完全可以接受。
 */
class CourseReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val alarmManager: AlarmManager,
    private val isHolidayUseCase: IsHolidayUseCase,
) {

    /**
     * 调度全部课程的提醒（替换现有所有闹钟）
     *
     * @param exceptions 课时例外（停课 / 改期）—— 决定哪些天不上、哪些天挪到别处
     */
    suspend fun rescheduleAll(
        courses: List<Course>,
        semesterStartMillis: Long?,
        exceptions: List<CourseSessionException> = emptyList(),
    ) {
        if (semesterStartMillis == null) return
        val today = LocalDate.now()
        // 覆盖窗口：常规 4 周 + 所有例外涉及的日期（改期到第 5 周后也要响）
        val dates = schedulingWindow(today, exceptions)
        cancelAll(courses, dates)
        for (course in courses) {
            if (!course.hasReminder) continue
            for (targetDate in dates) {
                scheduleCourse(course, targetDate, semesterStartMillis, exceptions)
            }
        }
    }

    /**
     * 覆盖窗口 = 常规的「今天起 4 周」∪ 所有例外涉及的日期
     *
     * 为什么要把例外拉进来：改期可能把课挪到 4 周之外（例如下学期开学那天），
     * 只按 4 周窗口排 → 挪过去的那天不响。
     */
    private fun schedulingWindow(
        today: LocalDate,
        exceptions: List<CourseSessionException>,
    ): List<LocalDate> {
        val dates = sortedSetOf<LocalDate>()
        for (offset in 0..3) {
            dates += today.plusWeeks(offset.toLong())
        }
        for (exception in exceptions) {
            val original = SemesterDateResolver.toLocalDate(exception.date)
            if (!original.isBefore(today)) dates += original
            val moved = exception.movedToDate?.let { SemesterDateResolver.toLocalDate(it) }
            if (moved != null && !moved.isBefore(today)) dates += moved
        }
        return dates.toList()
    }

    /**
     * 调度某门课在某一天的事件（**逐课时**排提醒）
     *
     * 节假日避让与周次过滤是「按天」的，所以放在外层；
     * 每个课时各自算触发时刻、各自排一个闹钟。
     */
    private fun scheduleCourse(
        course: Course,
        targetDate: LocalDate,
        semesterStartMillis: Long,
        exceptions: List<CourseSessionException>,
    ) {
        // 计算 targetDate 是第几周（基于学期开始日期）
        //
        // Phase 30 P6.0：统一委托给 SemesterDateResolver（周次换算的单一真源）。
        // 改之前这里是内联的一份 ChronoUnit.DAYS 计算，跟 WeekCalculator / DateUtils
        // 各写各的 —— 三套口径只要有一处对不上，就会安静地错一天。
        val weekNumber = SemesterDateResolver.weekNumberOf(
            targetDate,
            SemesterDateResolver.toLocalDate(semesterStartMillis),
        ) ?: return

        // Phase 30 P6.2：先按例外解析出「这天实际上哪些课时要上」
        // （停课 → 没有课时；改期 → 这天多一节从别处挪来的）
        val resolved = CourseSessionExceptionApplier.resolve(course, targetDate, exceptions)
        if (resolved.isEmpty()) return

        // Phase 29：周次过滤**按课时做**（课时的 weeks 优先，空的回落课程级）
        //
        // 同一门课的不同上课时段可能不是每周都上 —— 整门课一刀切的话，
        // 「周一 1-4 周 + 周三 5-16 周」这种课，第 5 周连周三那节的提醒都不会排。
        val daySessions = resolved.filter {
            WeeksRule.appliesToWeek(
                weekNumber = weekNumber,
                rule = it.session.resolvedWeeks(course.weeks),
            )
        }
        if (daySessions.isEmpty()) return

        // ===== Phase 8 Sub-step 7：节假日避让 =====
        // 用 runBlocking 是因为 AlarmManager 是同步 API；节假日判断是轻量 Room 查询
        //
        // ⚠️ **改期挪来的课不避让** —— 用户明确说了「那天要上课」，
        // 那天的节假日跟他这节课没关系。常规课时照常避让。
        val isHoliday = runBlocking { isHolidayUseCase(targetDate) }
        for (item in daySessions) {
            if (isHoliday && !item.movedIn) {
                Log.i(TAG, "[HolidayAware] skip course=${course.id} date=$targetDate (HOLIDAY)")
                continue
            }
            scheduleSession(course, item, targetDate)
        }
    }

    /**
     * 排一个课时的提醒
     *
     * @param item 这天实际上要上的一个课时（可能是改期挪来的）
     */
    private fun scheduleSession(
        course: Course,
        item: ResolvedCourseSession,
        targetDate: LocalDate,
    ) {
        val session = item.session
        val startLocalTime = LocalTime.of(item.startTime / 60, item.startTime % 60)
        val courseStart = LocalDateTime.of(targetDate, startLocalTime)
        val triggerAt = courseStart.minusMinutes(course.reminderMinutes.toLong())
        if (triggerAt.isBefore(LocalDateTime.now())) return

        val triggerMillis = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = requirePendingIntent(
            courseId = course.id,
            slot = slotOf(session),
            targetDate = targetDate,
            courseName = course.name,
            // Phase 28 P10：通知里的教师 / 地点用**这个课时**的值（没有就回落课程级）
            teacher = session.resolvedTeacher(course.teacher),
            location = session.resolvedLocation(course.location),
            reminderMinutes = course.reminderMinutes,
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                    // ⚠️ 降级成**非精确**闹钟：闹钟照样会响，但系统不保证准点
                    // （Doze 下可能推迟几十分钟甚至几小时）。
                    //
                    // 以前 course 这条路径**静默降级**，日志里一点痕迹都没有；
                    // task / event 两个 scheduler 都有这一行。现在三个口径对齐 ——
                    // 排查「提醒迟到」时，日志能直接看出是不是权限问题。
                    Log.w(
                        TAG,
                        "fallback to inexact alarm (canScheduleExactAlarms=false) " +
                            "for course=${course.id} date=$targetDate",
                    )
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "setExactAndAllowWhileIdle 被拒：${se.message}")
        }
    }

    /**
     * 取消全部课程提醒
     *
     * ## ⚠️ 这里**全量遍历**所有槽位，不按当前课表算
     *
     * 旧实现按「当前课表的课时序号」逐个取消 —— 一旦课表改过，
     * 旧闹钟的槽位就对不上了，闹钟留在系统里，触发时弹一条
     * 「课已经删掉了」的通知。
     *
     * 现在把该门课在该日期下的**每一个**槽位都取消一遍：
     * - 新排的闹钟（槽位 = `sortOrder`）→ 取消掉 ✅
     * - 课表改过之前的旧闹钟（槽位 = 老的序号）→ 也在遍历范围内 → 取消掉 ✅
     * - 升级前版本排下的闹钟（老编码）→ 同样被清掉 ✅（**版本兼容**）
     */
    fun cancelAll(courses: List<Course>, dates: List<LocalDate>) {
        for (course in courses) {
            for (targetDate in dates) {
                for (slot in 0 until SESSION_SLOTS) {
                    // Phase 31：**判空**。
                    //
                    // `buildPendingIntent` 用 `FLAG_NO_CREATE` —— 没有已存在的 PendingIntent 时
                    // `PendingIntent.getBroadcast` 返回 **null**（SDK 签名是 @Nullable）。
                    // 以前这里把它当非空用 → Kotlin 平台类型检查抛 NPE。
                    //
                    // 而 `cancelAll` 是在 `rescheduleAll` **排闹钟之前**调用的，
                    // 且遍历 32 个槽位 × 全部课程 × 全部日期 —— 绝大多数槽位根本没排过闹钟，
                    // **必然命中 null** → NPE → 课程提醒一条都排不上。
                    // 在 BootReceiver 里这个 NPE 还会连坐掉零钱池与节假日提醒的调度。
                    val pi = buildPendingIntent(
                        courseId = course.id,
                        slot = slot,
                        targetDate = targetDate,
                        courseName = "",
                        teacher = "",
                        location = "",
                        reminderMinutes = 0,
                        mutable = false,
                    )
                    if (pi != null) {
                        alarmManager.cancel(pi)
                    }
                }
            }
        }
    }

    /**
     * 这个课时在闹钟标识里占的槽位
     *
     * 用 `sortOrder`（课程内的显示序号）—— 同一份课表内稳定，
     * 且不会因为「同一天另一节课被停掉」而移位。
     */
    private fun slotOf(session: CourseSession): Int =
        session.sortOrder.coerceIn(0, SESSION_SLOTS - 1)

    /**
     * Phase 31：构造 PendingIntent，**可能返回 null**。
     *
     * `FLAG_NO_CREATE` 的语义是「只取已存在的，不存在就返回 null」——
     * 这正是取消逻辑需要的（凭空创建一个 PendingIntent 再取消是浪费）。
     * 但 SDK 对 `getBroadcast` 的签名是 `@Nullable`，以前这里声明成非空
     * → Kotlin 对平台类型插入空检查 → **抛 NPE**。
     *
     * @param mutable true = `FLAG_UPDATE_CURRENT`（排闹钟用，必定非空）；
     *                 false = `FLAG_NO_CREATE`（取消用，可能为 null）
     */
    private fun buildPendingIntent(
        courseId: Long,
        slot: Int,
        targetDate: LocalDate,
        courseName: String,
        teacher: String,
        location: String,
        reminderMinutes: Int,
        mutable: Boolean = true,
    ): PendingIntent? {
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            action = ACTION_COURSE_REMINDER
            putExtra(EXTRA_COURSE_ID, courseId)
            putExtra(EXTRA_COURSE_NAME, courseName)
            putExtra(EXTRA_COURSE_TEACHER, teacher)
            putExtra(EXTRA_COURSE_LOCATION, location)
            putExtra(EXTRA_REMINDER_MINUTES, reminderMinutes)
            putExtra(EXTRA_TARGET_DATE, targetDate.toEpochDay())
            putExtra(EXTRA_SLOT, slot)
            // Uri 里也带槽位 —— data 是 PendingIntent 身份的一部分，
            // 少了它同门课同一天的两个课时会被当成同一个闹钟（后者顶掉前者）。
            data = android.net.Uri.parse(
                DeepLinks.courseReminderUri(courseId, targetDate.toEpochDay(), slot),
            )
        }
        val requestCode = requestCodeFor(courseId, targetDate.dayOfWeek.value, slot)
        val flags = if (mutable) (PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    else (PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            flags,
        )
    }

    /**
     * Phase 31：排闹钟用的 PendingIntent（`FLAG_UPDATE_CURRENT`，必定非空）。
     *
     * 与 [buildPendingIntent] 分开，是因为两条路径对 null 的处理要求相反：
     * 排闹钟必须拿到实例，取消则允许「本来就没有」。
     */
    private fun requirePendingIntent(
        courseId: Long,
        slot: Int,
        targetDate: LocalDate,
        courseName: String,
        teacher: String,
        location: String,
        reminderMinutes: Int,
    ): PendingIntent = checkNotNull(
        buildPendingIntent(
            courseId = courseId,
            slot = slot,
            targetDate = targetDate,
            courseName = courseName,
            teacher = teacher,
            location = location,
            reminderMinutes = reminderMinutes,
            mutable = true,
        ),
    ) { "FLAG_UPDATE_CURRENT 的 PendingIntent 不可能为 null（课程 $courseId 槽位 $slot）" }

    companion object {
        private const val TAG = "CourseReminder"

        const val ACTION_COURSE_REMINDER = "com.example.personalassistant.action.COURSE_REMINDER"
        const val EXTRA_COURSE_ID = "courseId"
        const val EXTRA_COURSE_NAME = "courseName"
        const val EXTRA_COURSE_TEACHER = "teacher"
        const val EXTRA_COURSE_LOCATION = "location"
        const val EXTRA_REMINDER_MINUTES = "reminderMinutes"
        const val EXTRA_TARGET_DATE = "targetDateEpochDay"

        /**
         * Phase 30 P6.2：闹钟槽位（`course_sessions.sortOrder`，0 起）
         *
         * ⚠️ key 从 `"sessionIndex"` 改成了 `"slot"` —— 语义变了，名字得跟上。
         * 老闹钟的 extra 读不到（key 不一样），但 **Uri 里带着槽位**，
         * Receiver 优先读 Uri → 老闹钟依然能正确算出通知 id ✅
         */
        const val EXTRA_SLOT = "slot"

        /** 课程通知 ID 基址，避免与其它模块冲突 */
        const val NOTIFICATION_ID_BASE = 100_000

        // ===== 标识计算（Phase 28 P6）=====

        /** 每门课每天最多记 32 个课时（槽位占 5 bit） */
        const val SESSION_SLOTS = 32

        /** 7 天 × 32 个课时 */
        private const val DAY_SLOTS = 7 * SESSION_SLOTS

        /** 课程 id 取模（避免 courseId × 常数 溢出 Int） */
        private const val COURSE_KEY_MOD = 4_194_304L

        // ===== 通知 id 的位段（Phase 28 P9）=====

        /**
         * 槽位占 **5 bit**（0..31）
         *
         * 与 [SESSION_SLOTS] 对齐 —— 一门课一天超过 32 个课时才会绕回（现实中不可能）。
         */
        private const val SESSION_BITS = 5

        /**
         * 课程 id 占 **12 bit**（0..4095）
         *
         * 个人课表的课程数（Room 自增 id）远远到不了 4096。
         */
        private const val COURSE_BITS = 12

        /**
         * 日期占 **13 bit**（0..8191 天 ≈ 22.4 年）
         *
         * 基准日 [NOTIFICATION_EPOCH_DAY] 是 2024-01-01，8192 天后到 2046 年年中 ——
         * 够覆盖任何 realistically 会跑起来的安装周期。
         */
        private const val DAY_BITS = 13

        /** 日期位段能表示的天数 */
        private const val DAY_SLOTS_RANGE = 1 shl DAY_BITS

        /** 课程位段能表示的课程数 */
        private const val COURSE_SLOTS_RANGE = 1 shl COURSE_BITS

        /** 日期位段的基准日：2024-01-01（epochDay） */
        private const val NOTIFICATION_EPOCH_DAY = 19_723L

        /**
         * 闹钟 requestCode
         *
         * 组成：`courseKey × (7 × 32) + (星期几 - 1) × 32 + 槽位`
         *
         * - 课程部分先取模（[COURSE_KEY_MOD]）→ `4_194_304 × 224 ≈ 9.4 亿`，**不会溢出 Int**
         * - 槽位占 5 bit（0..31）—— 一门课一天超过 32 个课时才会撞（现实中不可能）
         *
         * ⚠️ requestCode **不是**闹钟的唯一标识 —— PendingIntent 的身份还包括 `data`，
         * 而这里的 `data`（闹钟 Uri）里带着**完整日期 + 槽位**。
         * 所以不同日期的同一个闹钟也不会互相覆盖。
         *
         * @param dayOfWeek 1=周一 … 7=周日
         * @param slot 课时的槽位（`course_sessions.sortOrder`，0 起）
         */
        fun requestCodeFor(courseId: Long, dayOfWeek: Int, slot: Int): Int {
            val courseKey = bounded(courseId, COURSE_KEY_MOD)
            val slotIndex = (dayOfWeek.coerceIn(1, 7) - 1) * SESSION_SLOTS +
                slot.coerceIn(0, SESSION_SLOTS - 1)
            return (courseKey * DAY_SLOTS + slotIndex).toInt()
        }

        /**
         * 通知 id —— **三个字段按位段拼进一个 Int**（Phase 28 P9）
         *
         * ## 位段布局（低位 → 高位）
         *
         * ```
         * ┌────────────────────┬──────────────┬───────────────┐
         * │ 日期 (13 bit)      │ 课程 (12 bit)│ 槽位 (5 bit)  │
         * └────────────────────┴──────────────┴───────────────┘
         * ```
         *
         * ## 为什么不再取模
         *
         * 旧实现是 `courseId % 4_194_304` + `epochDay % 8_192` 再乘加 ——
         * **取模必然产生别名**：两门 id 差 4_194_304 的课会拿到同一个通知 id，
         * 后弹的通知把先弹的顶掉，用户只看到一条。
         *
         * 改成按位段拼之后，**同一个位段里取值不同 ⇒ 拼出来的 id 一定不同**，
         * 不靠「概率上不撞」：
         * - 不同课程 → 课程位段不同 → id 不同
         * - 同一天不同课时 → 槽位位段不同 → id 不同
         * - 不同日期 → 日期位段不同 → id 不同
         *
         * ## 取值范围（写死在这里，别偷偷改）
         *
         * - 课程数 ≤ 4096（个人课表远远够用）
         * - 日期跨度 ≤ 8192 天 ≈ 22.4 年（基准日 2024-01-01，即到 2046 年年中）
         * - 每天每门课 ≤ 32 个课时
         *
         * 超出范围会**绕回**（绕回后与 N 年前的旧 id 相同）—— 但提醒只排未来几周，
         * 那时旧通知早就不在托盘里了。
         *
         * @param slot 课时的槽位（`course_sessions.sortOrder`，0 起）
         */
        fun notificationIdFor(courseId: Long, targetDate: LocalDate, slot: Int): Int {
            val dayOffset = bounded(targetDate.toEpochDay() - NOTIFICATION_EPOCH_DAY, DAY_SLOTS_RANGE.toLong())
            val courseKey = bounded(courseId, COURSE_SLOTS_RANGE.toLong())
            val slotIndex = slot.coerceIn(0, SESSION_SLOTS - 1)
            val packed = (dayOffset shl (COURSE_BITS + SESSION_BITS)) or
                (courseKey shl SESSION_BITS) or
                slotIndex.toLong()
            return NOTIFICATION_ID_BASE + packed.toInt()
        }

        /** 取模并保证非负（负 id 也要落在合法区间里） */
        private fun bounded(value: Long, mod: Long): Long = ((value % mod) + mod) % mod
    }
}
