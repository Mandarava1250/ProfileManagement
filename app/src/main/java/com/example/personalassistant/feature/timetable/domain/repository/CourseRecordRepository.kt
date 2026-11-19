package com.example.personalassistant.feature.timetable.domain.repository

import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import kotlinx.coroutines.flow.Flow

/**
 * 成绩记录仓储接口
 *
 * - 所有返回 Flow 的方法响应数据库变更
 * - 所有写入方法为 suspend
 *
 * ## 与 [com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository] 的分工
 *
 * 课表仓储管「课程本体 + 课时」，成绩记录仓储管「这门课的每一次成绩」。
 * 拆开是因为两者的生命周期不同：删课会连带删记录（CASCADE），
 * 但记录本身有独立的增删改需求（录一次期初、改一次期末）。
 */
interface CourseRecordRepository {

    // ===== 查询 =====

    /** 观察某门课的全部成绩记录（按记录时间排） */
    fun observeRecordsByCourse(courseId: Long): Flow<List<CourseRecord>>

    /** 观察全部成绩记录（响应式） */
    fun observeAllRecords(): Flow<List<CourseRecord>>

    /** 取某门课的全部成绩记录（同步） */
    suspend fun getRecordsByCourse(courseId: Long): List<CourseRecord>

    /** 取全部成绩记录（同步） */
    suspend fun getAllRecords(): List<CourseRecord>

    // ===== 写入 =====

    /** 新增或更新一条成绩记录；返回记录 id */
    suspend fun upsertRecord(record: CourseRecord): Long

    /** 删除一条成绩记录 */
    suspend fun deleteRecord(id: Long)

    /** 删除某门课的全部成绩记录 */
    suspend fun deleteRecordsByCourse(courseId: Long)

    /** 清空全部成绩记录（备份导入用） */
    suspend fun clearAll(): Int
}
