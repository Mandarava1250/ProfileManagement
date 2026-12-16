package com.example.personalassistant.feature.task.domain.repository

import com.example.personalassistant.feature.task.domain.model.TaskCategory
import kotlinx.coroutines.flow.Flow

/**
 * Phase 34：任务分类仓库
 *
 * 分类的读写入口。
 *
 * ⚠️ 改名 / 删除会**连带改 `tasks.category`** ——
 * 那一列存的是分类「名字」而不是 id（见 [TaskCategory] 的 KDoc），
 * 不跟着改就会留下软引用（任务上挂着一个已经不存在的分类名）。
 */
interface TaskCategoryRepository {

    /** 全部分类（内置在前，按 sortOrder 升序）。 */
    fun observeAll(): Flow<List<TaskCategory>>

    /** 按 id 查分类。 */
    suspend fun findById(id: Long): TaskCategory?

    /** 按规范化名（不区分大小写）查分类。 */
    suspend fun findByName(name: String): TaskCategory?

    /**
     * 新建分类。
     *
     * - 名字为空 → 返回 null
     * - 同名分类已存在 → 直接返回它（fetch-or-create）
     */
    suspend fun create(category: TaskCategory): TaskCategory?

    /**
     * 改名。
     *
     * - 名字为空 / 与别的分类重名 → 返回 null
     * - 同时把 `tasks.category` 里旧名的行改成新名
     */
    suspend fun rename(id: Long, newName: String): TaskCategory?

    /** 改色。 */
    suspend fun updateColor(id: Long, colorHex: Long): Boolean

    /**
     * 删除分类。
     *
     * - 内置分类不可删 → 返回 false
     * - 挂在它上面的任务**置空分类**（不删任务）
     */
    suspend fun delete(id: Long): Boolean
}
