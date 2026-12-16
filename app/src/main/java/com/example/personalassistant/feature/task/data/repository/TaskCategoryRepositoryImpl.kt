package com.example.personalassistant.feature.task.data.repository

import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.feature.task.data.local.TaskCategoryDao
import com.example.personalassistant.feature.task.data.local.TaskCategoryEntity
import com.example.personalassistant.feature.task.data.mapper.toDomain
import com.example.personalassistant.feature.task.data.mapper.toEntity
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 34：任务分类仓库实现
 *
 * 全部写操作都走 IO 线程（与 [TaskRepositoryImpl] 同一口径）。
 */
@Singleton
class TaskCategoryRepositoryImpl @Inject constructor(
    private val dao: TaskCategoryDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : TaskCategoryRepository {

    override fun observeAll(): Flow<List<TaskCategory>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun findById(id: Long): TaskCategory? = withContext(ioDispatcher) {
        dao.findById(id)?.toDomain()
    }

    override suspend fun findByName(name: String): TaskCategory? = withContext(ioDispatcher) {
        dao.findByNormalizedName(normalize(name))?.toDomain()
    }

    override suspend fun create(category: TaskCategory): TaskCategory? = withContext(ioDispatcher) {
        val normalized = normalize(category.name)
        if (normalized.isEmpty()) return@withContext null
        // 同名已存在 → fetch-or-create，直接返回已有的那条
        dao.findByNormalizedName(normalized)?.let { return@withContext it.toDomain() }

        val rowId = dao.insert(
            category.toEntity().copy(
                nameNormalized = normalized,
                displayName = category.name.trim(),
                createdAt = System.currentTimeMillis(),
            )
        )
        // -1 = 被 UNIQUE 约束挡下（并发下别人先插了）→ 回头查那条
        val id = if (rowId > 0L) {
            rowId
        } else {
            dao.findByNormalizedName(normalized)?.id ?: return@withContext null
        }
        dao.findById(id)?.toDomain()
    }

    override suspend fun rename(id: Long, newName: String): TaskCategory? = withContext(ioDispatcher) {
        val trimmed = newName.trim()
        val normalized = normalize(trimmed)
        if (normalized.isEmpty()) return@withContext null

        val current = dao.findById(id) ?: return@withContext null
        // 重名检查：排除自己
        val conflict = dao.findByNormalizedName(normalized)
        if (conflict != null && conflict.id != id) return@withContext null

        val oldName = current.displayName
        if (oldName != trimmed) {
            // ⚠️ tasks.category 存的是名字 —— 不跟着改就会留下软引用
            dao.renameTasksCategory(oldName, trimmed, System.currentTimeMillis())
        }
        dao.rename(id, trimmed, normalized)
        dao.findById(id)?.toDomain()
    }

    override suspend fun updateColor(id: Long, colorHex: Long): Boolean = withContext(ioDispatcher) {
        dao.updateColor(id, colorHex) > 0
    }

    override suspend fun delete(id: Long): Boolean = withContext(ioDispatcher) {
        val current = dao.findById(id) ?: return@withContext false
        // 内置分类不可删 —— 与记账 / 日历侧同一口径
        if (current.isDefault) return@withContext false
        // 挂在它上面的任务置空分类（不删任务）
        dao.clearTasksCategory(current.displayName, System.currentTimeMillis())
        dao.deleteById(id) > 0
    }

    /** 规范化名（trim + lowercase）—— 与 [TaskCategory] 的默认值同一口径。 */
    private fun normalize(name: String): String = name.trim().lowercase()

    /** 备份导出用：全表快照。 */
    suspend fun getAllEntities(): List<TaskCategoryEntity> = withContext(ioDispatcher) {
        dao.getAll()
    }
}
