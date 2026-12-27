package com.example.personalassistant.feature.calendar.data.repository

import androidx.room.withTransaction
import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.feature.calendar.data.local.EventDao
import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.calendar.data.local.EventExDateEntity
import com.example.personalassistant.feature.calendar.data.mapper.coursesPerDay
import com.example.personalassistant.feature.calendar.data.mapper.buildDayCourses
import com.example.personalassistant.feature.calendar.data.mapper.toDomain
import com.example.personalassistant.feature.calendar.data.mapper.toEntity
import com.example.personalassistant.feature.calendar.domain.model.CalendarHabitItem
import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItem
import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItemKind
import com.example.personalassistant.feature.calendar.domain.model.DayDetail
import com.example.personalassistant.feature.calendar.domain.model.DaySummary
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.model.MonthSummary
import com.example.personalassistant.feature.calendar.domain.repository.CalendarDisplayRepository
import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceExpander
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule
import com.example.personalassistant.feature.calendar.domain.util.CalendarTaskFilter
import com.example.personalassistant.feature.calendar.domain.util.WeekCalculator
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitCheckIn
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType
import com.example.personalassistant.feature.habit.domain.util.isScheduledOn
import com.example.personalassistant.feature.habit.domain.repository.HabitDisplayRepository
import com.example.personalassistant.feature.habit.domain.repository.HabitRepository
import com.example.personalassistant.feature.task.data.local.TaskDao
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.timetable.data.local.CourseDao
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionDao
import com.example.personalassistant.feature.timetable.data.local.CourseWithSessionRow
import com.example.personalassistant.feature.timetable.data.local.SemesterDao
// 课时例外实体 → 领域模型（本文件的 `toDomain` 已经被日历的 EventEntity 占了）
import com.example.personalassistant.feature.timetable.data.mapper.toDomain as toExceptionDomain
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 7c：CalendarRepository 的 Room 实现（含 Sub-step 2 联动聚合）
 *
 * ## 职责
 * - Event 单模块 CRUD（Sub-step 1）
 * - Event + Task + Course 的联动聚合（Sub-step 2）
 *
 * ## 跨模块依赖
 * - **接受这个妥协**：calendar 模块依赖 task/timetable 模块的 DAO
 *   （plan 写明的设计 + 跟 finance/timetable 模式一致）
 * - Hilt 通过 SingletonComponent 注入所有 DAO
 *
 * @Inject + @Singleton 让 Hilt 识别为单例，
 * 由 [com.example.personalassistant.feature.calendar.di.CalendarModule] 的 @Binds 绑定到接口。
 */
@Singleton
class CalendarRepositoryImpl @Inject constructor(
    // Phase 30 P6.4：批量写 / 删改要用事务（`withTransaction` 需要真 Room 实例）
    private val appDatabase: AppDatabase,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val courseDao: CourseDao,
    private val semesterDao: SemesterDao,
    // Phase 30 P6.3：课时例外（停课 / 改期）—— 日历要按「那天实际上有什么安排」投影
    private val courseSessionExceptionDao: CourseSessionExceptionDao,
    // Phase 20.3：日历「显示设置」（课程 / 清单项 / 已完成）
    private val calendarDisplayRepository: CalendarDisplayRepository,
    // Phase 20.3：「习惯打卡」开关复用习惯模块的（key = habit_show_in_calendar）
    private val habitDisplayRepository: HabitDisplayRepository,
    // Phase 24B：习惯数据（习惯定义 + 打卡记录）—— 日历侧只读，写走习惯域的 UseCase
    private val habitRepository: HabitRepository,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) : CalendarRepository {

    // ===== Event CRUD（Sub-step 1） =====

    /**
     * Phase 31：单日事件 = 「当天原生事件」+ 「重复事件当天展开出来的 occurrence」
     *
     * 重复事件在 `events` 表里只有**一行**（date = 首次发生日），
     * 所以「本周三的例会」在周三那天是查不到这一行的 —— 必须靠规则展开。
     *
     * 展开出来的 occurrence 是**虚拟**的：不落库，只是查询时现算一份。
     */
    override fun observeEventsByDate(date: Long): Flow<List<Event>> =
        combine(
            eventDao.observeByDate(date),
            eventDao.observeRecurringBefore(date),
        ) { sameDay, earlierRecurring ->
            // 当天原生的**非重复**事件直接进结果
            val plain = sameDay.filter { it.rrule == null }.map { it.toDomain() }
            // 重复事件一律走展开（包括「锚点正好是当天」的那一条）：
            // 它自己就是那天的 occurrence —— 展开器会按规则判断那天到底发不发生
            // （规则命中 → 产出一次；BYDAY 不含锚点那天 → 不产出）。
            //
            // ⚠️ 以前这里把当天原生的重复事件**丢掉**，而查询又只取「锚点早于当天」的 ——
            // 两边都没有 → 锚点在当天的重复事件，这天的第一次 occurrence 凭空消失。
            // 现在查询口径是「锚点 ≤ 当天」（见 [EventDao.observeRecurringBefore]），两边对上了。
            val virtual = expandOccurrences(earlierRecurring, date, date)
            (plain + virtual).sortedForDisplay()
        }

    /**
     * Phase 31：月视图 = 「非重复事件」+ 「重复事件在窗口内展开出来的 occurrence」
     *
     * ⚠️ 重复事件的**原始行不能直接进结果** —— 它的 date 是首次发生日，
     * 进了结果就会和「展开出来的同一天」重复一次。
     */
    override fun observeEventsByMonthRange(monthStart: Long, monthEnd: Long): Flow<List<Event>> =
        combine(
            eventDao.observeMonthRange(monthStart, monthEnd),
            eventDao.observeRecurringBefore(monthEnd),
        ) { inRange, recurring ->
            val plain = inRange.filter { it.rrule == null }.map { it.toDomain() }
            val virtual = expandOccurrences(recurring, monthStart, monthEnd)
            (plain + virtual).sortedForDisplay()
        }

    override fun observeUpcoming(today: Long, futureEnd: Long): Flow<List<Event>> =
        combine(
            eventDao.observeUpcoming(today, futureEnd),
            eventDao.observeRecurringBefore(futureEnd),
        ) { inRange, recurring ->
            val plain = inRange.filter { it.rrule == null }.map { it.toDomain() }
            val virtual = expandOccurrences(recurring, today, futureEnd)
            (plain + virtual).sortedForDisplay()
        }

    /**
     * Phase 31：把重复事件展开成窗口内的**虚拟 occurrence**
     *
     * - occurrence **不落库**，只是查询时现算一份（所以叫「虚拟」）
     * - 起止时刻按「锚点那天的时刻-of-day」搬到 occurrence 那天
     *   （按 LocalDate 重算，跨夏令时也不会漂一小时）
     * - 排除日取「RRULE 字符串里的」∪「`event_exdates` 表里的」——
     *   两边任一存在就生效，防止某一边丢了导致「被排除的那天又冒出来」
     */
    private suspend fun expandOccurrences(
        recurring: List<EventEntity>,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
    ): List<Event> {
        if (recurring.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        val rangeStart = toLocalDate(rangeStartMillis, zone)
        val rangeEnd = toLocalDate(rangeEndMillis, zone)
        val exDatesByEvent = loadExDates(recurring.map { it.id })
        return recurring.flatMap { entity ->
            val rule = entity.rrule?.let { RecurrenceRule.fromRfcString(it) } ?: return@flatMap emptyList()
            val anchorDate = toLocalDate(entity.date, zone)
            val merged = rule.copy(exDates = rule.exDates + (exDatesByEvent[entity.id] ?: emptySet()))
            val base = entity.toDomain()
            RecurrenceExpander.expandInRange(anchorDate, merged, rangeStart, rangeEnd).map { occurrenceDate ->
                base.copy(
                    date = occurrenceDate.atStartOfDay(zone).toInstant().toEpochMilli(),
                    startTime = shiftToDate(entity.startTime, occurrenceDate, zone),
                    endTime = shiftToDate(entity.endTime, occurrenceDate, zone),
                    recurrence = merged,
                )
            }
        }
    }

    /** Phase 31：批量读一批事件的排除日 */
    private suspend fun loadExDates(eventIds: List<Long>): Map<Long, Set<LocalDate>> {
        if (eventIds.isEmpty()) return emptyMap()
        return appDatabase.eventExDateDao().getByEventIds(eventIds)
            .groupBy { it.eventId }
            .mapValues { (_, rows) -> rows.map { LocalDate.ofEpochDay(it.exDate) }.toSet() }
    }

    /** Phase 31：把「锚点那天的时刻」搬到指定日期（跨夏令时也不会漂） */
    private fun shiftToDate(millis: Long?, date: LocalDate, zone: ZoneId): Long? {
        if (millis == null) return null
        val time = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    /** 时间戳 → 本地日历日 */
    private fun toLocalDate(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /**
     * 排序：与 DAO 的 `ORDER BY isAllDay DESC, startTime ASC` 保持一致
     * （SQLite 里 NULL 排最前，所以 startTime 为 null 的排前面）
     */
    private fun List<Event>.sortedForDisplay(): List<Event> =
        sortedWith(compareByDescending<Event> { it.isAllDay }.thenBy { it.startTime ?: Long.MIN_VALUE })

    override fun observeEventById(id: Long): Flow<Event?> =
        eventDao.observeById(id).map { it?.toDomain() }

    // Phase 31：重建事件提醒闹钟用（见 [RebuildEventRemindersUseCase]）
    //
    // ⚠️ DAO 方法是 **suspend**（返回 List），不是 Flow ——
    // 所以这里不能用上面 observe* 那种 `.map { list -> list.map { ... } }` 的写法。
    override suspend fun getEventsWithReminders(): List<Event> =
        eventDao.getEventsWithReminders().map { it.toDomain() }

    override suspend fun getEventById(id: Long): Event? =
        eventDao.getById(id)?.toDomain()

    override suspend fun addEvent(event: Event): Long {
        val id = eventDao.insert(event.toEntity())
        // Phase 31：排除日同步进 `event_exdates` 表
        saveEventExDates(id, event.recurrence?.exDates.orEmpty())
        return id
    }

    override suspend fun updateEvent(event: Event) {
        if (event.id <= 0L) return
        eventDao.update(event.toEntity())
        // Phase 31：排除日同步进 `event_exdates` 表（先清后插）
        saveEventExDates(event.id, event.recurrence?.exDates.orEmpty())
    }

    /**
     * Phase 31：保存某个事件的排除日（**先清后插**）
     *
     * 排除日数量天然很小（个位数），全删全插比 diff 更新更不容易出错。
     */
    private suspend fun saveEventExDates(eventId: Long, exDates: Set<LocalDate>) {
        // Phase 31：DAO 直接从 AppDatabase 取（不往 CoreModule 的绑定图里加 provider ——
        // 那边的绑定图正在并行改造，加新 provider 容易撞车；
        // BackupSerializer 对 TaskListDao 就是这么处理的）
        val dao = appDatabase.eventExDateDao()
        dao.deleteByEventId(eventId)
        if (exDates.isEmpty()) return
        dao.insertAll(
            exDates.map { date -> EventExDateEntity(eventId = eventId, exDate = date.toEpochDay()) },
        )
    }

    override suspend fun deleteEvent(id: Long) {
        eventDao.deleteById(id)
    }

    override suspend fun deleteEventsBefore(date: Long) {
        eventDao.deleteBefore(date)
    }

    // ===== Phase 30 P6.4：课程 → 日历事件 =====

    /**
     * 批量写入（一个事务）
     *
     * 一学期 100-200 个课次 —— 逐条 [addEvent] 就是 100-200 次事务，
     * 中途失败会留下「写了一半」的日历。这里整批一个事务，要么全成要么全回滚。
     */
    override suspend fun addEvents(events: List<Event>): List<Long> = withContext(dispatcher) {
        if (events.isEmpty()) return@withContext emptyList()
        appDatabase.withTransaction {
            eventDao.insertAll(events.map { it.toEntity() })
        }
    }

    override suspend fun findEventsByCourse(courseId: Long): List<Event> = withContext(dispatcher) {
        eventDao.getByLinkedCourse(courseId).map { it.toDomain() }
    }

    override suspend fun deleteEventsByCourse(courseId: Long): Int = withContext(dispatcher) {
        eventDao.deleteByLinkedCourse(courseId)
    }

    /**
     * 用一批新事件替换某门课已有的事件（删 + 插，一个事务）
     *
     * ⚠️ 删除和写入**必须原子** —— 分成两步的话，中途失败会留下
     * 「这门课的事件没了但没重建」的状态，用户一学期的课从日历上凭空消失。
     */
    override suspend fun replaceEventsByCourse(
        courseId: Long,
        events: List<Event>,
    ): List<Long> = withContext(dispatcher) {
        appDatabase.withTransaction {
            eventDao.deleteByLinkedCourse(courseId)
            if (events.isEmpty()) {
                emptyList()
            } else {
                eventDao.insertAll(events.map { it.toEntity() })
            }
        }
    }

    // ===== 联动聚合（Sub-step 2） =====

    override fun observeDayDetail(date: Long): Flow<DayDetail> {
        val dayEnd = date + ONE_DAY_MILLIS
        val dayOfWeek = dateToDayOfWeek(date)

        // Phase 20.7：跨午夜的事件（23:00 → 次日 01:00）的 date 字段是第一天，
        // 它的尾巴落在第二天 —— 只按 date 查，第二天就看不到它。
        // 所以再补一路「与这一天有交集」的带时刻事件，两路去重后合并。
        val eventsFlow = combine(
            eventDao.observeByDate(date),
            eventDao.observeOverlapping(date, dayEnd),
        ) { byDate, overlapping ->
            val ids = byDate.mapTo(HashSet()) { it.id }
            (byDate + overlapping.filter { it.id !in ids }).map { it.toDomain() }
        }

        // Phase 14：
        // - 用含已完成的查询 —— 日历里勾完的任务要留着，用户手动删除才消失
        // - 区间是闭区间，end 减 1ms 等于半开 [date, 次日 00:00)，
        //   否则次日 00:00 的任务会被相邻两天同时收录（同一条任务横跨两列）
        //
        // Phase 20.2（过滤点 1/3）：**带时间段的清单项按它占用的那几天出现**，
        // 而不是按 dueDate —— 所以这里除了「截止时间落在这一天」的，
        // 还要把「时段覆盖这一天」的带上（跨午夜的会出现在两天里）。
        //
        // ⚠️ 两路可能命中同一条（既有 dueDate 又有时段），按 id 去重。
        // 排序沿用 DAO 的口径：priority DESC, dueDate ASC。
        val tasksFlow = combine(
            taskDao.observeBetweenIncludingCompleted(date, dayEnd - 1),
            taskDao.observeAll(),
        ) { dueDateTasks, allTasks ->
            // 先转成 domain —— 过滤口径（[CalendarTaskFilter]）是按 domain 模型定的
            val dueDateDomain = dueDateTasks.map { it.toDomain() }
            val allDomain = allTasks.map { it.toDomain() }
            val timed = allDomain.filter {
                CalendarTaskFilter.isTimed(it) && CalendarTaskFilter.occupiesDay(it, date)
            }
            val dueDateIds = dueDateDomain.mapTo(HashSet()) { it.id }
            (dueDateDomain + timed.filter { it.id !in dueDateIds })
                .sortedWith(
                    compareByDescending<Task> { it.priority.dbValue }
                        .thenBy { it.dueDate }
                )
        }

        val semesterFlow = semesterDao.observeCurrent()

        // Phase 30 P6.3：课时例外（停课 / 改期）
        //
        // ⚠️ 必须拿**全部**例外，不能只按这一天的时间窗过滤 ——
        // 「改期」的例外记录挂在**原定日期**上，而它影响的课落在**新日期**。
        // 按这一天取范围，会把「上周三改到今天」的那条例外漏掉。
        val exceptionsFlow = courseSessionExceptionDao.observeAll()
            .map { list -> list.map { it.toExceptionDomain() } }

        // courses 依赖「这一天的课时」+ weekNumber，需要 semester 数据
        //
        // Phase 28 P6：改 JOIN `course_sessions` ——
        // 之前只查 `courses.dayOfWeek`（主时段镜像），主时段在周一的课，
        // **周三的日历上看不到**（漏课）。现在按课时查，那天的课都在。
        //
        // Phase 30 P6.3：改成查**全部 7 天**的课时（单条 `IN (1..7)`）——
        // 改期挪来的那一节要靠「原日期那天的课时」当锚点（时段 / 教师 / 地点都取自它），
        // 只查这一天的行就找不到锚点了。
        //
        // 两路数据合并：
        // - JOIN：这一门课的全部课时
        // - 镜像：没有课时记录的老课程兜底（用主时段镜像顶一个课时）
        //
        // Phase 30：**加学期过滤** —— 这两条 DAO 查询都只按 dayOfWeek 过滤，
        // 没有学期条件 → 上学期和这学期都有「周三 8 点」时，日历上会同时出现两门课。
        // 过滤放在**内存层**做（见 [isInCurrentSemester]），JOIN 路和镜像路用同一套口径。
        val coursesFlow = combine(
            courseDao.observeBySessionDays((1..7).toList()),
            courseDao.observeByDayOfWeekIn((1..7).toList()),
            semesterFlow,
            exceptionsFlow,
        ) { joined, mirrored, semester, exceptions ->
            val weekNumber = semester?.let { WeekCalculator.weekNumber(date, it.startDate, it.endDate) }
            // Phase 29：周次过滤**在投影里按课时做**（课时的 weeks 优先，空的回落课程级）——
            // 整门课一起过滤的话，「周一 1-4 周 + 周三 5-16 周」这种课在第 5 周会整门都不显示，
            // 而周三那节其实是要上的。
            val scope = semester?.name
            val scopedJoined = joined.filter { it.course.isInCurrentSemester(scope) }
            val scopedMirrored = mirrored.filter { it.isInCurrentSemester(scope) }
            buildDayCourses(
                scopedJoined,
                scopedMirrored,
                dayOfWeek,
                weekNumber,
                SemesterDateResolver.toLocalDate(date),
                exceptions,
                // Phase 31 2.5：学期开始日 —— 改期跨周时要靠它把改期课次换算回「原周」
                semester?.startDate?.let { SemesterDateResolver.toLocalDate(it) },
            )
        }

        // Phase 24B：习惯打卡 —— 当天所有（未归档）习惯的次数
        //
        // 口径与习惯模块的 HabitDayCell 对齐：
        // - count 永远是**当天**的次数（+ / − 按钮动的就是它）
        // - isMet：每日目标看当天；每周目标看**所在周累计**（跟习惯页的月度表一致）
        //
        // 所以这里要把整周的打卡记录一起拉出来 —— 单日的 observeCheckInsOn 算不出周累计。
        val weekStart = startOfWeekMillis(date)
        val weekEnd = weekStart + 7 * ONE_DAY_MILLIS - 1
        val habitsFlow: Flow<List<CalendarHabitItem>> = combine(
            habitRepository.observeHabits(),
            habitRepository.observeCheckInsInRange(weekStart, weekEnd),
        ) { habits, checkIns ->
            buildCalendarHabitItems(habits, checkIns, date)
        }

        // Phase 20.3：显示设置（课程 / 清单项 / 已完成 / 习惯打卡）
        // 习惯开关直接复用习惯模块的 HabitDisplayRepository（key = habit_show_in_calendar），
        // 两边共用同一个 key，用户只看到一个开关。
        val displayPrefsFlow = combine(
            calendarDisplayRepository.observe(),
            habitDisplayRepository.observeShowInCalendar(),
        ) { prefs, showHabits -> prefs.copy(showHabits = showHabits) }

        // Phase 24B：学期 + 习惯 合成一路（combine 最多 5 路，先折成 1 路）
        val extrasFlow = combine(semesterFlow, habitsFlow) { semester, habits -> semester to habits }

        return combine(
            eventsFlow,
            tasksFlow,
            coursesFlow,
            extrasFlow,
            displayPrefsFlow,
        ) { events, tasks, courses, extras, prefs ->
            val (semester, habits) = extras
            val weekNumber = semester?.let { WeekCalculator.weekNumber(date, it.startDate, it.endDate) }
            DayDetail(
                date = date,
                dayOfWeek = dayOfWeek,
                events = events,
                // Phase 20.3：清单项 / 已完成 两个开关在这里生效
                tasks = prefs.filterTasks(tasks),
                courses = if (prefs.showCourses) courses else emptyList(),
                // Phase 24B：习惯打卡开关在这里生效 —— 关掉就一条都不显示
                habits = if (prefs.showHabits) habits else emptyList(),
                weekNumber = weekNumber,
            )
        }
    }

    override fun observeUndatedTasks(): Flow<List<Task>> =
        taskDao.observeAll().map { entities ->
            entities.map { it.toDomain() }.filter { task ->
                CalendarTaskFilter.isUndated(task)
            }
        }

    override fun observeMonthSummary(monthStart: Long, monthEnd: Long, today: Long): Flow<MonthSummary> {
        // Phase 31：月汇总的事件角标要数**展开后的 occurrence**
        //
        // ⚠️ 以前直接查原始表（`eventDao.observeMonthRange`），而那条 SQL **不过滤 rrule** ——
        // 重复事件的原始行（date = 锚点）被当成 1 个普通事件，只记在锚点那天，
        // 其余 occurrence 所在的天全是 0（与「月事件列表里能看到 4 个 occurrence」直接矛盾）。
        //
        // 现在走 [observeEventsByMonthRange]（已展开的那条路径），再按 occurrence 的日期分组。
        val eventsFlow = observeEventsByMonthRange(monthStart, monthEnd)
            .map { list ->
                // 展开窗口的右端是**闭区间**，会带到「下个月 1 号」那一次 → 过滤掉
                list.filter { it.date in monthStart until monthEnd }
            }

        // 任务：observeBetween 用毫秒时间戳
        //
        // Phase 20.2（过滤点 2/3）：月汇总也要算上「带时间段的清单项」——
        // 它按**占用的那几天**计数（跨午夜的占两天），而不是按 dueDate。
        //
        // ⚠️ 口径统一走 [CalendarTaskFilter]（三个过滤点共用），别在这里另写一套。
        val tasksFlow = combine(
            taskDao.observeBetween(monthStart, monthEnd),
            taskDao.observeAll(),
        ) { dueDateTasks, allTasks ->
            MonthTaskBuckets(
                // 普通清单项：没有时间段的才按 dueDate 归（带时段的走下面那条路）
                plain = dueDateTasks.map { it.toDomain() }.filterNot { CalendarTaskFilter.isTimed(it) },
                // 带时段的清单项：与 observeBetween 一样只算**未完成**的
                timed = allTasks
                    .map { it.toDomain() }
                    .filter { CalendarTaskFilter.isTimed(it) && !it.isCompleted },
                completedPlain = allTasks.map { it.toDomain() }
                    .filter { it.isCompleted && it.dueDate != null && !CalendarTaskFilter.isTimed(it) },
                completedTimed = allTasks.map { it.toDomain() }
                    .filter { it.isCompleted && CalendarTaskFilter.isTimed(it) },
            )
        }

        // 课表：先按 dayOfWeek 分桶（DAO 拿所有 dayOfWeek 一次性拿）
        //
        // 当前学期（学期名 + 周次判定都靠它）
        val semesterFlow = semesterDao.observeCurrent()

        // ## ⚠️ 已知的简化策略（Phase 30 复核后保留，未改成「按周次范围查」）
        //
        // 现状是：**一次查 1..7 全部天**（单条 `IN` 查询），再在内存里
        // ① 按学期过滤 → ② 按 dayOfWeek 分桶 → ③ 按「今天所在的周次」判定是否开课。
        //
        // 代价（都是已知的不精确点，不是 bug）：
        //
        // 1. **SQL 不按学期过滤**：会把其它学期的课程也拉进来，靠内存层过滤掉
        //    （见 [isInCurrentSemester]）。课程规模只有几十条，多拉几行的代价可忽略；
        //    改成 SQL 过滤就得改 DAO 签名，而镜像兜底用的 `observeByDayOfWeek`
        //    没有学期参数（且它还被 `TimetableRepositoryImpl` 用着），两路口径会不一致。
        // 2. **周次判定用「今天所在的周次」一个值**摊到整月：`courses` 表没有 date 列，
        //    周次是字符串规则（`"1-16"` / `"1,3,5"`），SQL 层没法直接表达
        //    「只查这个月涉及的那几个周次」。所以月初在第 3 周、月末在第 8 周时，
        //    当月所有日期用的是**同一个**周次判定 —— 跨周月份的课程角标会不准。
        // 3. 要精确到「每周各自判定」，得按日期逐个算周次再逐个判 `appliesToWeek`，
        //    收益（角标更准）远小于改动面（重写月汇总的课程分布逻辑 + 补测试）。
        //
        // 所以这里**只更新注释、不硬改**：等月汇总的课程角标真的被用户报不准时再动。
        //
        // Phase 30 P6.3：课时例外（停课 / 改期）
        //
        // ⚠️ 必须拿**全部**例外，不能只按某一天的时间窗过滤 ——
        // 「改期」的例外记录挂在**原定日期**上，而它影响的课落在**新日期**。
        val exceptionsFlow = courseSessionExceptionDao.observeAll()
            .map { list -> list.map { it.toExceptionDomain() } }

        // Phase 28 P6：改 JOIN `course_sessions` ——
        // 之前按 `courses.dayOfWeek`（主时段镜像）分桶，主时段在周一的课
        // 在周三那天不计数（漏课）。现在按课时分桶：课在哪些天有课时就占哪几天。
        val coursesByDayFlow = combine(
            courseDao.observeBySessionDays((1..7).toList()),
            courseDao.observeByDayOfWeekIn((1..7).toList()),
            semesterFlow,
            exceptionsFlow,
        ) { joined, mirrored, semester, exceptions ->
            // 性能优化：原来对 1..7 各 observe 一次（7 条独立 Room 查询），
            // 现在改成单条 `IN (1..7)` 查询 —— 查询次数 7 → 1。
            //
            // ⚠️ 关键：必须补齐 1..7 全部 key。
            // 原来 7 次 observe 每条都返回该 dow 的列表（没课就是空 list），
            // 所以 map 里一定有 7 个 key；下游会遍历每个 dow 对应的「该月所有日期」，
            // 从而给 summary 补出当月每一天的 entry（哪怕那天没课）——
            // 若这里漏掉空 dow，那些日期就不会进 summary，
            // 「今天」的 isToday 标记也会跟着丢。补齐后结果与原来逐字相同。
            //
            // Phase 30：加学期过滤（JOIN 路和镜像路同一套口径）
            val scope = semester?.name
            val scopedJoined = joined.filter { it.course.isInCurrentSemester(scope) }
            val scopedMirrored = mirrored.filter { it.isInCurrentSemester(scope) }
            MonthCourseData(
                // 原始行 + 例外：逐日投影用（见 [countCoursesPerDay]）
                joined = scopedJoined,
                mirrored = scopedMirrored,
                exceptions = exceptions,
                semesterStartDate = semester?.startDate?.let { SemesterDateResolver.toLocalDate(it) },
            )
        }

        // Phase 24B：当月每天「有打卡记录的习惯数」
        //
        // 只算**未归档**的习惯 —— 归档的习惯不再参与日常，历史记录留着但不占月网格角标。
        val habitItemsFlow: Flow<Map<Long, List<Habit>>> = combine(
            habitRepository.observeHabits(),
            habitRepository.observeCheckInsInRange(monthStart, monthEnd - 1),
        ) { habits, checkIns ->
            val activeById = habits.associateBy { it.id }
            checkIns.asSequence()
                .filter { it.habitId in activeById }
                .groupBy { it.date }
                .mapValues { (_, list) ->
                    list.mapNotNull { activeById[it.habitId] }.distinctBy { it.id }
                }
        }

        // Phase 20.3：显示设置（课程 / 清单项 / 已完成 / 习惯打卡）
        val displayPrefsFlow = combine(
            calendarDisplayRepository.observe(),
            habitDisplayRepository.observeShowInCalendar(),
        ) { prefs, showHabits -> prefs.copy(showHabits = showHabits) }

        // Phase 24B：显示设置（周次不再走这里—— 课程角标改为逐日投影，周次按**那天**算）
        val extrasFlow = displayPrefsFlow

        return combine(
            eventsFlow,
            tasksFlow,
            coursesByDayFlow,
            habitItemsFlow,
            extrasFlow,
        ) { events, tasks, coursesData, habitItems, extras ->
            val prefs = extras
            val summary = mutableMapOf<Long, DaySummary>()

            // 1. events 分组
            events.groupBy { it.date }.forEach { (date, evList) ->
                val existing = summary[date] ?: DaySummary(date = date)
                summary[date] = existing.copy(
                    eventCount = evList.size,
                    items = existing.items + evList.map { event ->
                        CalendarMonthItem(
                            sourceId = event.id,
                            title = event.title,
                            kind = CalendarMonthItemKind.EVENT,
                            colorArgb = event.color.toLong() and 0xFFFF_FFFFL,
                        )
                    },
                )
            }

            // 2. tasks 分组
            //
            // Phase 20.3：「清单项」开关关掉 → 这一整段不算（徽章上不显示清单项个数）
            if (prefs.showTasks) {
                // 2a. 普通清单项（task.dueDate 是毫秒时间戳，需要归到当天 00:00；null dueDate 跳过）
                tasks.plain.filter { it.dueDate != null }
                    .groupBy { startOfDayMillis(it.dueDate!!) }
                    .forEach { (date, tList) ->
                        if (date in monthStart until monthEnd) {
                            val existing = summary[date] ?: DaySummary(date = date)
                            summary[date] = existing.copy(
                                taskCount = existing.taskCount + tList.size,
                                items = existing.items + tList.map { task ->
                                    CalendarMonthItem(
                                        sourceId = task.id,
                                        title = task.title,
                                        kind = CalendarMonthItemKind.TASK,
                                    )
                                },
                            )
                        }
                    }
                // 2b. Phase 20.2：带时段的清单项按**占用的那几天**计数（跨午夜的占两天）
                tasks.timed.forEach { task ->
                    CalendarTaskFilter.occupiedDays(task).forEach { day ->
                        if (day in monthStart until monthEnd) {
                            val existing = summary[day] ?: DaySummary(date = day)
                            summary[day] = existing.copy(
                                taskCount = existing.taskCount + 1,
                                items = existing.items + CalendarMonthItem(
                                    sourceId = task.id,
                                    title = task.title,
                                    kind = CalendarMonthItemKind.TASK,
                                ),
                            )
                        }
                    }
                }
                tasks.completedPlain.filter { it.dueDate != null }
                    .groupBy { startOfDayMillis(it.dueDate!!) }
                    .forEach { (date, tList) ->
                        if (date in monthStart until monthEnd) {
                            val existing = summary[date] ?: DaySummary(date = date)
                            summary[date] = existing.copy(
                                completedTaskCount = existing.completedTaskCount + tList.size,
                                items = existing.items + tList.map { task ->
                                    CalendarMonthItem(
                                        sourceId = task.id,
                                        title = task.title,
                                        kind = CalendarMonthItemKind.TASK,
                                        isCompleted = true,
                                    )
                                },
                            )
                        }
                    }
                tasks.completedTimed.forEach { task ->
                    CalendarTaskFilter.occupiedDays(task).forEach { day ->
                        if (day in monthStart until monthEnd) {
                            val existing = summary[day] ?: DaySummary(date = day)
                            summary[day] = existing.copy(
                                completedTaskCount = existing.completedTaskCount + 1,
                                items = existing.items + CalendarMonthItem(
                                    sourceId = task.id,
                                    title = task.title,
                                    kind = CalendarMonthItemKind.TASK,
                                    isCompleted = true,
                                ),
                            )
                        }
                    }
                }
            }

            // 3. courses：**逐日投影**（与日视图同一套口径）
            //
            // Phase 31 第五批：以前是「按星期几分桶 + 用**今天所在的周次**摊到整月」——
            // 月初在第 3 周、月末在第 8 周时整月用同一个周次，跨周月份的角标会不准。
            // 现在对月内每一天单独投影一次，周次按**那天**算。
            val monthDates = enumerateDatesInRange(monthStart, monthEnd)
            val dayCourses = if (prefs.showCourses) {
                coursesPerDay(
                    joinedRows = coursesData.joined,
                    mirroredCourses = coursesData.mirrored,
                    exceptions = coursesData.exceptions,
                    semesterStartDate = coursesData.semesterStartDate,
                    dates = monthDates,
                )
            } else {
                emptyMap()
            }
            monthDates.forEach { date ->
                // Phase 20.3：关掉「课程」开关 → 课程数记 0，
                // 但**仍然要建出这一天的 entry**（isToday 标记挂在 entry 上）。
                val existing = summary[date] ?: DaySummary(date = date)
                val courses = dayCourses[date].orEmpty()
                summary[date] = existing.copy(
                    courseCount = courses.size,
                    items = existing.items + courses.map { course ->
                        CalendarMonthItem(
                            sourceId = course.id,
                            title = course.name,
                            kind = CalendarMonthItemKind.COURSE,
                            colorArgb = course.color.toLong() and 0xFFFF_FFFFL,
                        )
                    },
                )
            }

            // 4. 习惯打卡（Phase 24B）
            //
            // 关掉「习惯打卡」开关 → 这一整段不算（月网格上不显示习惯角标）。
            if (prefs.showHabits) {
                habitItems.forEach { (date, habits) ->
                    if (date in monthStart until monthEnd) {
                        val existing = summary[date] ?: DaySummary(date = date)
                        summary[date] = existing.copy(
                            habitCount = habits.size,
                            items = existing.items + habits.map { habit ->
                                CalendarMonthItem(
                                    sourceId = habit.id,
                                    title = habit.name,
                                    kind = CalendarMonthItemKind.HABIT,
                                    isCompleted = true,
                                )
                            },
                        )
                    }
                }
            }

            // 5. 标记 today
            summary[today]?.let { summary[today] = it.copy(isToday = true) }

            summary
        }
            // 性能优化：上面这坨「分组 + 按 dayOfWeek 摊到每一天」是 O(n) 的重活，
            // 原来跑在收集者的上下文里（UI 侧 = 主线程）→ 月份数据一多就会掉帧。
            // flowOn 把整条上游（含 combine 的 transform）挪到 IO 线程；
            // Room 查询仍走 Room 内部 executor，产出的数据逐字相同。
            .flowOn(dispatcher)
    }

    // ===== 工具方法 =====

    /**
     * 这门课在「当前学期视图」里要不要显示
     *
     * ## 口径
     *
     * - **有当前学期** → 只显示 `semester` **精确等于**当前学期名的课。
     *   「精确匹配」而不是「包含」，跟课表页一致
     *   （`TimetableRepository.observeCoursesWithSessions(semesterName)` 按名字精确查），
     *   也跟 DAO 层既有约定一致（`observeBySemester` / `getBySemester` 都是精确匹配）。
     *   同一门课在课表页和日历页不会出现「这边有那边没有」的分歧。
     *
     * - **没有当前学期** → **不过滤**（全部显示）。
     *   此时 weekNumber 也是 null（见 `WeekCalculator.weekNumber`：学期外返回 null），
     *   本来就没有学期/周次维度；而且这是本次改造**之前**的行为，
     *   保持不变以免引入额外的行为变更。
     *
     * ## 「未归学期」的课程（`semester == null`）怎么办
     *
     * 有当前学期时它们**不显示**。理由：
     * - 课表页同样不显示它们（课表页按学期名精确查），两边口径一致；
     * - 课程编辑页新建课程时学期是**必填**（`CourseEditUiState.isValid` 里
     *   `!isEdit && semester.isBlank()` 直接判非法），编辑页也会把空学期回填成当前学期，
     *   所以 `semester == null` 只可能来自「删掉了学期行」（外键 `ON DELETE SET NULL`）
     *   或旧备份导入 —— 这类数据本来就「不属于任何学期」，
     *   把它算进当前学期反而会造出「上学期删了但课还赖在日历上」的幽灵课程。
     *
     * @param currentSemesterName 当前学期名；null = 没有当前学期 → 不过滤
     */
    private fun CourseEntity.isInCurrentSemester(currentSemesterName: String?): Boolean =
        currentSemesterName == null || semester == currentSemesterName

    /**
     * 毫秒时间戳 → ISO dayOfWeek（1=周一, 7=周日）
     *
     * ⚠️ 这里**必须**用本地时区换算。
     * 旧写法 `LocalDate.ofEpochDay(dateMillis / ONE_DAY_MILLIS)` 是 **UTC** 口径：
     * 在 UTC+8 的上海，一天里的前 8 个小时（00:00~07:59）会被算成**前一天** ——
     * 于是「今天周三」在凌晨被显示成「周二」，课程被划到错误的星期几。
     */
    private fun dateToDayOfWeek(dateMillis: Long): Int {
        return Instant.ofEpochMilli(dateMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .dayOfWeek.value
    }

    /**
     * 把任意时刻的毫秒时间戳归到当天 00:00
     */
    private fun startOfDayMillis(timestamp: Long): Long {
        val date = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        return date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    /**
     * Phase 24B：所在周的周一 00:00（毫秒时间戳）
     *
     * 周起始日是周一（与 CalendarViewModel.computeWeekRange 同一套口径）。
     */
    private fun startOfWeekMillis(date: Long): Long {
        val zone = ZoneId.systemDefault()
        val localDate = Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
        val monday = localDate.minusDays((localDate.dayOfWeek.value - 1).toLong())
        return monday.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /**
     * Phase 24B：把「习惯 + 一周的打卡记录」拼成日历侧的习惯条目
     *
     * - count：当天（[date]）的次数 —— + / − 按钮动的就是它
     * - isMet：每日目标看当天；每周目标看所在周累计（与习惯页月度表口径一致）
     */
    private fun buildCalendarHabitItems(
        habits: List<Habit>,
        checkIns: List<HabitCheckIn>,
        date: Long,
    ): List<CalendarHabitItem> {
        val dayCounts = HashMap<Long, Int>()
        val weekCounts = HashMap<Long, Int>()
        checkIns.forEach { checkIn ->
            weekCounts[checkIn.habitId] = (weekCounts[checkIn.habitId] ?: 0) + checkIn.count
            if (checkIn.date == date) {
                dayCounts[checkIn.habitId] = (dayCounts[checkIn.habitId] ?: 0) + checkIn.count
            }
        }
        return habits.filter { it.isScheduledOn(date) }.map { habit ->
            val count = dayCounts[habit.id] ?: 0
            val met = if (habit.targetType == HabitTargetType.WEEKLY) {
                (weekCounts[habit.id] ?: 0) >= habit.targetCount
            } else {
                count >= habit.targetCount
            }
            CalendarHabitItem(
                habitId = habit.id,
                name = habit.name,
                color = habit.color,
                count = count,
                targetCount = habit.targetCount,
                isMet = met,
            )
        }
    }

    /**
     * 列出月范围内的**所有日期**（00:00 时间戳），按时间升序。
     *
     * 逐日投影用它。复用 [enumerateDatesForDayOfWeek]而不另写一套日期遍历 ——
     * 时区口径必须与课程分桶那边一致。
     */
    private fun enumerateDatesInRange(monthStart: Long, monthEnd: Long): List<Long> {
        val out = mutableListOf<Long>()
        for (dow in 1..7) {
            out += enumerateDatesForDayOfWeek(monthStart, monthEnd, dow)
        }
        return out.sorted()
    }

    /**
     * 列出月范围内 dayOfWeek = dow 的所有日期（00:00 时间戳）
     */
    private fun enumerateDatesForDayOfWeek(monthStart: Long, monthEnd: Long, dow: Int): List<Long> {
        // 同 [dateToDayOfWeek]：必须按**本地时区**换算，UTC 口径会让凌晨的日期整体前移一天。
        // [monthEnd] 是开区间（exclusive），所以减 1 毫秒再取日期。
        val startDate = Instant.ofEpochMilli(monthStart)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val endDate = Instant.ofEpochMilli(monthEnd - 1)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        var cursor = startDate
        // 找到第一个 dayOfWeek = dow 的日期
        while (cursor.dayOfWeek.value != dow && cursor <= endDate) {
            cursor = cursor.plusDays(1)
        }
        val dates = mutableListOf<Long>()
        while (cursor <= endDate) {
            dates.add(cursor.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
            cursor = cursor.plusDays(7)
        }
        return dates
    }

    companion object {
        const val ONE_DAY_MILLIS: Long = 24L * 60L * 60L * 1000L
    }

    // ===== Phase 8 Sub-step 3 全局搜索 =====

    override fun searchEvents(keyword: String): Flow<List<Event>> =
        eventDao.searchEvents(LikeEscape.contains(keyword)).map { list -> list.map { it.toDomain() } }

    // ===== Phase 20.1：清单项时间段 =====

    /**
     * 给清单项设置 / 清除时间段
     *
     * - 走 TaskDao 直接改 `startAt` / `endAt` 两列（其它列原样保留）
     * - id 不存在 → 静默 no-op
     */
    override suspend fun setTaskTimeRange(taskId: Long, startAt: Long?, endAt: Long?) {
        val entity = taskDao.getById(taskId) ?: return
        taskDao.update(
            entity.copy(
                startAt = startAt,
                endAt = endAt,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }
}

/**
 * Phase 20.2：月汇总里的清单项分两桶
 *
 * - [plain]：没有时间段的（按 dueDate 归到某一天）
 * - [timed]：带时间段的（按占用的那几天归，跨午夜的占两天）
 */
private data class MonthTaskBuckets(
    val plain: List<Task> = emptyList(),
    val timed: List<Task> = emptyList(),
    val completedPlain: List<Task> = emptyList(),
    val completedTimed: List<Task> = emptyList(),
)

/**
 * 月汇总用的课程数据
 *
 * 带上**原始行**与**例外** —— 逐日投影要它们（见 [countCoursesPerDay]）。
 *
 * 停课 / 改期那几天必须走日视图那套精确口径，
 * 否则月视图角标与日视图直接矛盾。
 */
private data class MonthCourseData(
    /** 「课程 × 课时」的 JOIN 行（该课程的全部课时） */
    val joined: List<CourseWithSessionRow>,
    /** 没有课时记录的老课程（主时段镜像兜底） */
    val mirrored: List<CourseEntity>,
    /** 全部课时例外（停课 / 改期） */
    val exceptions: List<CourseSessionException>,
    /** 学期开始日（改期跨周时用来把改期课次换算回「原周」） */
    val semesterStartDate: LocalDate?,
)

// ===== 跨模块 Entity → Domain 映射（轻量版，定义在这里避免污染 task/timetable） =====
// Phase 8 Sub-step 9 Step 4：CourseEntity / SemesterEntity 的 toDomain 已迁到
// com.example.personalassistant.feature.timetable.data.mapper.CourseMappers，
// 这里只保留 TaskEntity.toDomain（calendar 不依赖 task/data/mapper 以避免循环）。

internal fun TaskEntity.toDomain(): Task = Task(
    id = id,
    title = title,
    description = description,
    dueDate = dueDate,
    priority = com.example.personalassistant.feature.task.domain.model.TaskPriority.fromDb(priority),
    isCompleted = isCompleted,
    category = category,
    reminderTime = reminderTime,
    reminderOffsetMinutes = reminderOffsetMinutes,
    createdAt = createdAt,
    updatedAt = updatedAt,
    repeatType = com.example.personalassistant.feature.task.domain.model.RepeatType.fromDb(repeatType),
    repeatEndDate = repeatEndDate,
    repeatDays = repeatDays,
    manualOrder = manualOrder,
    // Phase 20.2：时间段与金额 —— 日历要靠它们判断「这是不是一个时段块」
    //
    // 金额两侧的单位不一样：`tasks.amount` 这一列是整数「分」（Phase 31 3.3），
    // 而 [Task] 领域模型仍是「元」（任务模块不在本轮 Long 化范围内）→ 在这个边界上换算。
    // 直接透传会把 12.34 元变成 1234 元。
    amount = amount?.let { centsToYuan(it) },
    startAt = startAt,
    endAt = endAt,
)
