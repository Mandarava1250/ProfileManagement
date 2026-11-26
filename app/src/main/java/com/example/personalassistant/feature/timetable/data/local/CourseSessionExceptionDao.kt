package com.example.personalassistant.feature.timetable.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 课时例外 DAO —— 调课 / 请假记录（Phase 30 P6）
 *
 * ## 关于唯一索引 `(courseId, date)`
 *
 * 一门课一天最多一条例外。DAO 层面用 `OnConflictStrategy.REPLACE` 兜住：
 * 同一门课同一天再记一次调课，会**替换**掉原来那条，而不是留下两条互相打架的记录。
 *
 * 但 REPLACE 是「先删后插」—— 行 id 会变。所以调用方不能拿着旧 id 去改一条
 * 已经存在的例外，得用 `(courseId, date)` 定位。
 */
@Dao
interface CourseSessionExceptionDao {

    /** 全部例外（按日期升序） */
    @Query("SELECT * FROM course_session_exceptions ORDER BY `date` ASC")
    fun observeAll(): Flow<List<CourseSessionExceptionEntity>>

    /**
     * 一次性取全部（备份快照用）
     *
     * 与 [observeAll] 的区别：这个是**一次性**的（不是 Flow）——
     * 备份要的是「此刻的完整快照」，不是「一直在监听的流」。
     */
    @Query("SELECT * FROM course_session_exceptions ORDER BY `date` ASC")
    suspend fun getAll(): List<CourseSessionExceptionEntity>

    /**
     * 某段日期区间内的例外（**左闭右开**，与记账域口径一致）
     *
     * 调课 / 请假都要看未来几周 —— 提醒调度也要靠它把窗口从「4 周」扩到「全部例外」。
     */
    @Query(
        "SELECT * FROM course_session_exceptions " +
            "WHERE `date` >= :fromMillis AND `date` < :toMillis " +
            "ORDER BY `date` ASC"
    )
    fun observeInRange(fromMillis: Long, toMillis: Long): Flow<List<CourseSessionExceptionEntity>>

    /** 某门课的全部例外 */
    @Query("SELECT * FROM course_session_exceptions WHERE `courseId` = :courseId ORDER BY `date` ASC")
    fun observeByCourse(courseId: Long): Flow<List<CourseSessionExceptionEntity>>

    /** 按 id 取一条 */
    @Query("SELECT * FROM course_session_exceptions WHERE `id` = :id")
    suspend fun findById(id: Long): CourseSessionExceptionEntity?

    /** 按 (课程, 日期) 取一条 —— 「这天这门课有没有例外」 */
    @Query("SELECT * FROM course_session_exceptions WHERE `courseId` = :courseId AND `date` = :date")
    suspend fun findByCourseAndDate(courseId: Long, date: Long): CourseSessionExceptionEntity?

    /**
     * 写入一条例外
     *
     * REPLACE：同一门课同一天只保留一条。
     *
     * @return 行 id（REPLACE 替换时是**新** id —— 旧 id 会失效）
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CourseSessionExceptionEntity): Long

    /**
     * 批量写入（备份导入用）
     *
     * REPLACE：同一批里若出现相同 `(courseId, date)`，后写的替换先写的。
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<CourseSessionExceptionEntity>)

    /**
     * Phase 31：按主键**更新**一条例外（不删行）。
     *
     * `insertAll` 是 REPLACE 语义 = 「删旧行 + 插新行」：
     * - 会触发 `course_session_exceptions.courseId → courses.id` 的 CASCADE；
     * - 而且行 id 会变（REPLACE 分配新 id），下游拿着旧 id 的引用就失效了。
     *
     * 备份合并时用 UPDATE 覆盖 → 行 id 不变，也不触发级联删除。
     */
    @Update
    suspend fun update(entity: CourseSessionExceptionEntity)

    /** 撤销一条例外（撤调课 / 取消请假） */
    @Query("DELETE FROM course_session_exceptions WHERE `id` = :id")
    suspend fun deleteById(id: Long)

    /** 删课程时连带清（外键 CASCADE 也会做，这里是显式兜底） */
    @Query("DELETE FROM course_session_exceptions WHERE `courseId` = :courseId")
    suspend fun deleteByCourseId(courseId: Long)

    /** 清空（备份导入前用） */
    @Query("DELETE FROM course_session_exceptions")
    suspend fun clearAll()
}
