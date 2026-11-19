package com.example.personalassistant.feature.timetable.data.repository

import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.repository.CourseRecordRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * 单元测试用的最小 [CourseRecordRepository] stub
 *
 * 与 [FakeTimetableRepository] 同款思路：内存表 + 自增 id，
 * 写完立刻 emit，observe 的订阅者能同步看到变化。
 *
 * 排序口径与生产 DAO 一致（`recordedAt, id` 升序）——
 * 页面层会再排一次「倒序」，但仓储这一层要跟真库一样，
 * 否则测试里的顺序假设跟线上对不上。
 */
class FakeCourseRecordRepository : CourseRecordRepository {

    private val recordsState = MutableStateFlow<List<CourseRecord>>(emptyList())

    /** 自增 id（新建记录时分配） */
    private var nextId: Long = 1L

    /** 写入次数（测试断言用） */
    var upsertCount: Int = 0
        private set

    /** 删除次数（测试断言用） */
    var deleteCount: Int = 0
        private set

    override fun observeRecordsByCourse(courseId: Long): Flow<List<CourseRecord>> =
        recordsState.map { list -> list.filter { it.courseId == courseId } }

    override fun observeAllRecords(): Flow<List<CourseRecord>> = recordsState

    override suspend fun getRecordsByCourse(courseId: Long): List<CourseRecord> =
        recordsState.value.filter { it.courseId == courseId }

    override suspend fun getAllRecords(): List<CourseRecord> = recordsState.value

    override suspend fun upsertRecord(record: CourseRecord): Long {
        upsertCount++
        val resolved = if (record.id > 0L) record else record.copy(id = nextId++)
        recordsState.value = (recordsState.value.filterNot { it.id == resolved.id } + resolved)
            .sortedWith(compareBy({ it.recordedAt }, { it.id }))
        return resolved.id
    }

    override suspend fun deleteRecord(id: Long) {
        deleteCount++
        recordsState.value = recordsState.value.filterNot { it.id == id }
    }

    override suspend fun deleteRecordsByCourse(courseId: Long) {
        recordsState.value = recordsState.value.filterNot { it.courseId == courseId }
    }

    override suspend fun clearAll(): Int {
        val size = recordsState.value.size
        recordsState.value = emptyList()
        return size
    }

    // ===== 测试辅助 helpers =====

    /** 塞一条记录（id = 0 时自动分配） */
    suspend fun seed(record: CourseRecord) {
        val resolved = if (record.id > 0L) record else record.copy(id = nextId++)
        recordsState.value = (recordsState.value.filterNot { it.id == resolved.id } + resolved)
            .sortedWith(compareBy({ it.recordedAt }, { it.id }))
    }

    /** 当前全部记录 */
    fun all(): List<CourseRecord> = recordsState.value
}
