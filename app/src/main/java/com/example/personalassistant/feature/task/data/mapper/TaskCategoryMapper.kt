package com.example.personalassistant.feature.task.data.mapper

import com.example.personalassistant.feature.task.data.local.TaskCategoryEntity
import com.example.personalassistant.feature.task.domain.model.TaskCategory

/**
 * Phase 34：TaskCategoryEntity ↔ TaskCategory 的双向映射
 *
 * 规范化名的算法与 [com.example.personalassistant.feature.task.domain.model.Tag.normalize] 一致
 * （trim + lowercase），保证「Work」与「 work 」是同一个分类。
 */
internal fun TaskCategoryEntity.toDomain(): TaskCategory = TaskCategory(
    id = id,
    name = displayName,
    nameNormalized = nameNormalized,
    colorHex = colorHex,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isDefault = isDefault,
    createdAt = createdAt,
)

internal fun TaskCategory.toEntity(): TaskCategoryEntity = TaskCategoryEntity(
    id = id,
    nameNormalized = nameNormalized,
    displayName = name,
    colorHex = colorHex,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isDefault = isDefault,
    createdAt = createdAt,
)
