package com.example.personalassistant.feature.task.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Phase 34：任务分类 DAO
 *
 * 约定与 [TagDao] 一致：
 * - insert 用 `IGNORE` —— 同名插入静默成功（上层拿到 -1 时再按规范化名查已有那条）
 * - 排序统一 `sortOrder ASC, createdAt ASC` —— 内置分类在前（seed 时 sortOrder 就小）
 */
@Dao
interface TaskCategoryDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(category: TaskCategoryEntity): Long

    /** 整行覆盖（备份合并路径用 —— 与 [insert] 的 IGNORE 策略配套）。 */
    @Update
    suspend fun update(category: TaskCategoryEntity)

    @Query("DELETE FROM task_categories WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /** 全部分类（内置在前）。 */
    @Query("SELECT * FROM task_categories ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<TaskCategoryEntity>>

    @Query("SELECT * FROM task_categories ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getAll(): List<TaskCategoryEntity>

    @Query("SELECT * FROM task_categories WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): TaskCategoryEntity?

    /** 按规范化名（不区分大小写）查分类。 */
    @Query("SELECT * FROM task_categories WHERE nameNormalized = :nameNormalized LIMIT 1")
    suspend fun findByNormalizedName(nameNormalized: String): TaskCategoryEntity?

    /** 按显示名查分类 —— 任务上的 `tasks.category` 存的是名字，靠它反查颜色。 */
    @Query("SELECT * FROM task_categories WHERE displayName = :displayName LIMIT 1")
    suspend fun findByDisplayName(displayName: String): TaskCategoryEntity?

    @Query("UPDATE task_categories SET displayName = :displayName, nameNormalized = :nameNormalized WHERE id = :id")
    suspend fun rename(id: Long, displayName: String, nameNormalized: String): Int

    @Query("UPDATE task_categories SET colorHex = :colorHex WHERE id = :id")
    suspend fun updateColor(id: Long, colorHex: Long): Int

    /** 把 `tasks.category` 里等于旧名的行改成新名 —— 改名不留软引用。 */
    @Query("UPDATE tasks SET category = :newName, updatedAt = :now WHERE category = :oldName")
    suspend fun renameTasksCategory(oldName: String, newName: String, now: Long): Int

    /** 删除分类时把挂在它上面的任务**置空**（不删任务）。 */
    @Query("UPDATE tasks SET category = NULL, updatedAt = :now WHERE category = :name")
    suspend fun clearTasksCategory(name: String, now: Long): Int

    // ===== Phase 34：备份导出 / 导入 =====

    /** 批量插入（IGNORE，与 [insert] 一致）。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategories(categories: List<TaskCategoryEntity>): List<Long>

    /** 清空分类表（备份导入用）。 */
    @Query("DELETE FROM task_categories")
    suspend fun clearCategories(): Int
}
