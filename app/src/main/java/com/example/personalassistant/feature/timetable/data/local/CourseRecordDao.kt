package com.example.personalassistant.feature.timetable.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 成绩记录 DAO —— 「一门课」的多次成绩
 *
 * 与 [com.example.personalassistant.feature.timetable.data.local.CourseSessionDao] 同款风格：
 * 写操作 `suspend`，观察用 `Flow`，同步查询用 `suspend fun`。
 *
 * ## 排序口径
 *
 * 所有「取一批记录」的查询都按 `recordedAt, id` 排 ——
 * `recordedAt` 是业务时间（决定「哪条是现有成绩」），`id` 是**同刻**时的稳定次序
 * （两条记录 recordedAt 完全相同时，后插入的那条 id 更大，算「更新」）。
 */
@Dao
interface CourseRecordDao {

    // ===== 写入 =====

    /** 插入一条成绩记录，返回新行 id */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: CourseRecordEntity): Long

    /** 批量插入成绩记录（REPLACE，与 [insert] 一致） */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<CourseRecordEntity>)

    /**
     * Phase 31：按主键**更新**一条成绩（不删行）。
     *
     * `insertAll` 是 REPLACE 语义 = 「删旧行 + 插新行」，
     * 会触发 `course_records.courseId → courses.id` 的 CASCADE，
     * 把这门课下的其它数据一起带走。UPDATE 不删行 → 安全。
     */
    @Update
    suspend fun update(record: CourseRecordEntity)

    // ===== 删除 =====

    /** 删掉某门课的全部成绩记录 */
    @Query("DELETE FROM course_records WHERE courseId = :courseId")
    suspend fun deleteByCourseId(courseId: Long)

    /** 删掉一条成绩记录 */
    @Query("DELETE FROM course_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    // ===== 查询 =====

    /** 某门课的全部成绩记录，按记录时间排 */
    @Query("SELECT * FROM course_records WHERE courseId = :courseId ORDER BY recordedAt, id")
    suspend fun getByCourseId(courseId: Long): List<CourseRecordEntity>

    /** 观察某门课的全部成绩记录（编辑页用） */
    @Query("SELECT * FROM course_records WHERE courseId = :courseId ORDER BY recordedAt, id")
    fun observeByCourseId(courseId: Long): Flow<List<CourseRecordEntity>>

    /** 观察全部成绩记录（响应式） */
    @Query("SELECT * FROM course_records ORDER BY courseId, recordedAt, id")
    fun observeAll(): Flow<List<CourseRecordEntity>>

    /** 全表扫（备份导出快照用；接入备份时用得上） */
    @Query("SELECT * FROM course_records")
    suspend fun getAll(): List<CourseRecordEntity>

    /**
     * 清空成绩记录表（备份导入用）
     *
     * ⚠️ 与其它「备份没带就不清」的表不同，这里**无条件清**：
     * `course_records` 是 `courses` 的子表（courseId → courses.id，CASCADE），
     * 而导入流程里 `courses` 是**整表替换**的。
     * 若不清，旧备份导入后残留的记录会指向已经不存在的课程（孤儿行），
     * 甚至挂到 id 相同但内容已不同的新课程上 —— 那是「静默错数据」，比清空更糟。
     */
    @Query("DELETE FROM course_records")
    suspend fun clearAll(): Int
}
