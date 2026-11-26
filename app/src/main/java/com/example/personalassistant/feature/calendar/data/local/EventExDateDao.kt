package com.example.personalassistant.feature.calendar.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Phase 31：重复事件排除日（EXDATE）表
 *
 * 写入策略：**先按 eventId 全删再全插**（见 CalendarRepositoryImpl.saveEventExDates）。
 * 排除日数量天然很小（个位数），全删全插比 diff 更新更不容易出错。
 */
@Dao
interface EventExDateDao {

    /** 某个事件的全部排除日 */
    @Query("SELECT * FROM event_exdates WHERE eventId = :eventId ORDER BY exDate ASC")
    suspend fun getByEventId(eventId: Long): List<EventExDateEntity>

    /** 一批事件的排除日（查询层一次性把窗口内所有事件的排除日捞出来） */
    @Query("SELECT * FROM event_exdates WHERE eventId IN (:eventIds) ORDER BY exDate ASC")
    suspend fun getByEventIds(eventIds: List<Long>): List<EventExDateEntity>

    /** 批量写入（唯一索引冲突时覆盖） */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<EventExDateEntity>)

    /** 清掉某个事件的全部排除日（保存前先清一次） */
    @Query("DELETE FROM event_exdates WHERE eventId = :eventId")
    suspend fun deleteByEventId(eventId: Long): Int

    /** 全表（备份导出用） */
    @Query("SELECT * FROM event_exdates ORDER BY eventId ASC, exDate ASC")
    suspend fun getAll(): List<EventExDateEntity>

    /** 清空（备份导入用） */
    @Query("DELETE FROM event_exdates")
    suspend fun clearAll(): Int
}
