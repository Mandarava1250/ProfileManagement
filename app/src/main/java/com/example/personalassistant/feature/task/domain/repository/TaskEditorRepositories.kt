package com.example.personalassistant.feature.task.domain.repository

import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.model.TaskWorkspaceState

interface TaskDraftRepository {
    fun loadDraft(): TaskFormSnapshot?
    fun saveDraft(draft: TaskFormSnapshot)
    fun clearDraft()
}

interface TaskTemplateRepository {
    fun loadAll(): List<TaskTemplate>
    fun loadTemplateFields(): TaskTemplateFields
    fun saveTemplateFields(fields: TaskTemplateFields)

    /** 同名模板复用原 id，避免重复列表。 */
    fun save(template: TaskTemplate): List<TaskTemplate>

    fun delete(id: String): List<TaskTemplate>
}

interface TaskWorkspaceRepository {
    fun loadWorkspace(): TaskWorkspaceState
    fun saveWorkspace(state: TaskWorkspaceState)
}
