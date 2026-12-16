package com.example.personalassistant.feature.task.data.repository

import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * Phase 34：单元测试用的最小 [TaskCategoryRepository] stub
 *
 * 与 [FakeTaskRepository] 同一路子：只实现本组测试真正用到的那几条路径，
 * 其余抛 [NotImplementedError] —— 免得 Fake 越写越大，最后跟真实现各走各的。
 *
 * 行为与真实现对齐的要点：
 * - 名字按 **trim + lowercase** 规范化后判重
 * - 重名时 [create] 返回已有那条（fetch-or-create）
 * - [rename] 重名 → 返回 null
 * - [delete] 内置分类（[TaskCategory.isDefault]）→ 返回 false（不可删）
 */
class FakeTaskCategoryRepository(
    initial: List<TaskCategory> = emptyList(),
) : TaskCategoryRepository {

    private val categoriesState = MutableStateFlow<List<TaskCategory>>(emptyList())

    /** 预置分类（测试可自行塞进去） */
    init {
        if (initial.isNotEmpty()) categoriesState.value = initial
    }

    override fun observeAll(): Flow<List<TaskCategory>> =
        categoriesState.map { list -> list.sortedWith(compareBy({ it.sortOrder }, { it.createdAt })) }

    override suspend fun findById(id: Long): TaskCategory? =
        categoriesState.value.firstOrNull { it.id == id }

    override suspend fun findByName(name: String): TaskCategory? =
        categoriesState.value.firstOrNull { it.nameNormalized == normalize(name) }

    override suspend fun create(category: TaskCategory): TaskCategory? {
        val normalized = normalize(category.name)
        if (normalized.isEmpty()) return null
        findByName(category.name)?.let { return it }
        val created = category.copy(
            id = if (category.id > 0L) category.id else categoriesState.value.size + 1L,
            nameNormalized = normalized,
            name = category.name.trim(),
            createdAt = System.currentTimeMillis(),
        )
        categoriesState.value = categoriesState.value + created
        return created
    }

    override suspend fun rename(id: Long, newName: String): TaskCategory? {
        val trimmed = newName.trim()
        val normalized = normalize(trimmed)
        if (normalized.isEmpty()) return null
        val current = findById(id) ?: return null
        val conflict = findByName(trimmed)
        if (conflict != null && conflict.id != id) return null
        val renamed = current.copy(name = trimmed, nameNormalized = normalized)
        categoriesState.value = categoriesState.value.map { if (it.id == id) renamed else it }
        return renamed
    }

    override suspend fun updateColor(id: Long, colorHex: Long): Boolean {
        val current = findById(id) ?: return false
        categoriesState.value = categoriesState.value.map {
            if (it.id == id) it.copy(colorHex = colorHex) else it
        }
        return current.id == id
    }

    override suspend fun delete(id: Long): Boolean {
        val current = findById(id) ?: return false
        if (current.isDefault) return false
        categoriesState.value = categoriesState.value.filter { it.id != id }
        return true
    }

    private fun normalize(name: String): String = name.trim().lowercase()
}
