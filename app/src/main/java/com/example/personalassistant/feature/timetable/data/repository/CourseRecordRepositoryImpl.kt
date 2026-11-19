package com.example.personalassistant.feature.timetable.data.repository

import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.feature.timetable.data.local.CourseRecordDao
import com.example.personalassistant.feature.timetable.data.mapper.toDomain
import com.example.personalassistant.feature.timetable.data.mapper.toEntity
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.repository.CourseRecordRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 成绩记录仓储实现
 *
 * 与 [TimetableRepositoryImpl] 同款风格：写操作切到 IO 线程，读操作直接返回 Flow。
 *
 * 这里**没有事务**：成绩记录是独立的一行，没有「课程 + 课时」那种多表联动，
 * 单条 upsert / 单条 delete 都是原子的。
 */
@Singleton
class CourseRecordRepositoryImpl @Inject constructor(
    private val courseRecordDao: CourseRecordDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CourseRecordRepository {

    override fun observeRecordsByCourse(courseId: Long): Flow<List<CourseRecord>> =
        courseRecordDao.observeByCourseId(courseId).map { list -> list.map { it.toDomain() } }

    override fun observeAllRecords(): Flow<List<CourseRecord>> =
        courseRecordDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getRecordsByCourse(courseId: Long): List<CourseRecord> =
        withContext(ioDispatcher) {
            courseRecordDao.getByCourseId(courseId).map { it.toDomain() }
        }

    override suspend fun getAllRecords(): List<CourseRecord> = withContext(ioDispatcher) {
        courseRecordDao.getAll().map { it.toDomain() }
    }

    override suspend fun upsertRecord(record: CourseRecord): Long = withContext(ioDispatcher) {
        courseRecordDao.insert(record.toEntity())
    }

    override suspend fun deleteRecord(id: Long) = withContext(ioDispatcher) {
        courseRecordDao.deleteById(id)
    }

    override suspend fun deleteRecordsByCourse(courseId: Long) = withContext(ioDispatcher) {
        courseRecordDao.deleteByCourseId(courseId)
    }

    override suspend fun clearAll(): Int = withContext(ioDispatcher) {
        courseRecordDao.clearAll()
    }
}
