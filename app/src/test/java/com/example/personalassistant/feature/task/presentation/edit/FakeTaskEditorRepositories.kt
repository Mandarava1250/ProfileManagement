package com.example.personalassistant.feature.task.presentation.edit

import android.net.Uri
import com.example.personalassistant.core.storage.AttachmentImportResult
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.TaskAttachmentManager
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.model.TaskWorkspaceState
import com.example.personalassistant.feature.task.domain.repository.TaskDraftRepository
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import com.example.personalassistant.feature.task.domain.repository.TaskWorkspaceRepository

internal class FakeTaskDraftRepository(
    var draft: TaskFormSnapshot? = null,
) : TaskDraftRepository {
    var saveCount: Int = 0
    var clearCount: Int = 0

    override fun loadDraft(): TaskFormSnapshot? = draft

    override fun saveDraft(draft: TaskFormSnapshot) {
        this.draft = draft
        saveCount++
    }

    override fun clearDraft() {
        draft = null
        clearCount++
    }
}

internal class FakeTaskTemplateRepository(
    var templates: MutableList<TaskTemplate> = mutableListOf(),
    var fields: TaskTemplateFields = TaskTemplateFields(),
) : TaskTemplateRepository {
    override fun loadAll(): List<TaskTemplate> = templates.toList()
    override fun loadTemplateFields(): TaskTemplateFields = fields
    override fun saveTemplateFields(fields: TaskTemplateFields) {
        this.fields = fields
    }

    override fun save(template: TaskTemplate): List<TaskTemplate> {
        templates.removeAll { it.id == template.id }
        templates += template
        return templates.toList()
    }

    override fun delete(id: String): List<TaskTemplate> {
        templates.removeAll { it.id == id }
        return templates.toList()
    }
}

internal class FakeTaskWorkspaceRepository(
    var state: TaskWorkspaceState = TaskWorkspaceState(),
) : TaskWorkspaceRepository {
    override fun loadWorkspace(): TaskWorkspaceState = state

    override fun saveWorkspace(state: TaskWorkspaceState) {
        this.state = state
    }
}

internal class FakeTaskAttachmentManager : TaskAttachmentManager {
    val deleted = mutableListOf<String>()
    var copyResult = AttachmentImportResult(emptyList(), 0)
    var copyStoredResult: AttachmentImportResult? = null

    override suspend fun copyAll(uris: List<Uri>): AttachmentImportResult = copyResult

    override suspend fun copyStored(attachments: List<StoredAttachment>): AttachmentImportResult =
        copyStoredResult ?: AttachmentImportResult(
            stored = attachments.map { it.copy(uri = it.uri + ".copy") },
            failedCount = 0,
        )

    override suspend fun delete(uriString: String) {
        deleted += uriString
    }

    override suspend fun deleteAll(attachments: List<StoredAttachment>) {
        deleted += attachments.map { it.uri }
    }
}
