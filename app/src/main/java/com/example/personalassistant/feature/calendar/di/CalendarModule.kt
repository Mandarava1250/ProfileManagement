package com.example.personalassistant.feature.calendar.di

import com.example.personalassistant.feature.calendar.data.CalendarCourseEventGenerator
import com.example.personalassistant.feature.calendar.data.reminder.EventAlarmManagerReminderScheduler
import com.example.personalassistant.feature.calendar.data.repository.CalendarRepositoryImpl
import com.example.personalassistant.feature.calendar.domain.repository.CalendarRepository
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.timetable.domain.CourseEventGenerator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton

/**
 * Phase 7c：calendar 模块的 Hilt 绑定
 *
 * - CalendarRepositoryImpl 已通过 @Inject constructor + @Singleton 自标注，
 *   这里只需把接口绑到实现
 * - 所有 UseCase 都有 @Inject constructor，无需 @Provides
 *
 * 提前到 Sub-step 3 创建：日历 ViewModel 用了 @HiltViewModel，
 * 编译时需要完整的 Hilt component graph 才能生成 ViewModelProvider.Factory。
 *
 * ## Phase 8 Sub-step 1 新增：Event 端 ReminderScheduler 绑定
 * - 用 @Named("event") 区分 task 模块的默认 ReminderScheduler 绑定（走 Composite）
 * - Event 端只走 AlarmManager，不引入 WorkManager 分支（plan 决策 1）
 * - EventAlarmManagerReminderScheduler 的 REQUEST_CODE_BASE = 60_000，避免与任务段 50_000 撞码
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class CalendarModule {

    @Binds
    @Singleton
    abstract fun bindCalendarRepository(impl: CalendarRepositoryImpl): CalendarRepository

    /**
     * Event 端专用 ReminderScheduler 绑定（Phase 8 Sub-step 1）。
     *
     * UseCase 注入时用 `@Named("event")` 限定符选择此绑定。
     */
    @Binds
    @Singleton
    @Named(NAMED_EVENT)
    abstract fun bindEventReminderScheduler(
        impl: EventAlarmManagerReminderScheduler,
    ): ReminderScheduler

    /**
     * Phase 30 P6.4：课表侧端口 [CourseEventGenerator] 的绑定
     *
     * ⚠️ **绑定放在日历侧，不是课表侧** —— 这是端口化的要点：
     * 端口接口住在**使用方**（课表），但实现和绑定都住在**提供方**（日历）。
     * 于是 Hilt 图里只有 `calendar → timetable` 这一个方向，
     * 不会出现 `timetable → calendar` 的反向依赖（那会跟 calendar → timetable 构成环）。
     *
     * 课表的 `TimetableViewModel` 只注入这个接口，编译期就看不见日历侧的任何类型。
     */
    @Binds
    @Singleton
    abstract fun bindCourseEventGenerator(
        impl: CalendarCourseEventGenerator,
    ): CourseEventGenerator

    companion object {
        const val NAMED_EVENT = "eventReminderScheduler"
    }
}