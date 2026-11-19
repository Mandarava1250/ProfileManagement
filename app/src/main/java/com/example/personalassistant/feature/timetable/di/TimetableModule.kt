package com.example.personalassistant.feature.timetable.di

import com.example.personalassistant.feature.timetable.data.repository.CourseRecordRepositoryImpl
import com.example.personalassistant.feature.timetable.data.repository.TimetableRepositoryImpl
import com.example.personalassistant.feature.timetable.data.repository.TimeSlotRepositoryImpl
import com.example.personalassistant.feature.timetable.domain.repository.CourseRecordRepository
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import com.example.personalassistant.feature.timetable.domain.repository.TimeSlotRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 课表模块 Hilt 绑定
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TimetableModule {

    @Binds
    @Singleton
    abstract fun bindTimetableRepository(
        impl: TimetableRepositoryImpl
    ): TimetableRepository

    @Binds
    @Singleton
    abstract fun bindTimeSlotRepository(
        impl: TimeSlotRepositoryImpl
    ): TimeSlotRepository

    /** Phase 30：成绩记录仓储（`course_records`） */
    @Binds
    @Singleton
    abstract fun bindCourseRecordRepository(
        impl: CourseRecordRepositoryImpl
    ): CourseRecordRepository
}