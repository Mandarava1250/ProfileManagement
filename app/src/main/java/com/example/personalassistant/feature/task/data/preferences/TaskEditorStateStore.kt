package com.example.personalassistant.feature.task.data.preferences

import android.content.Context
import com.example.personalassistant.feature.task.domain.model.ChecklistFilter
import com.example.personalassistant.feature.task.domain.model.ChecklistGroup
import com.example.personalassistant.feature.task.domain.model.ChecklistSort
import com.example.personalassistant.feature.task.domain.model.ChecklistView
import com.example.personalassistant.feature.task.domain.model.FilterExpression
import com.example.personalassistant.feature.task.domain.model.SmartList
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskQuadrant
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.model.TaskWorkspaceState
import com.example.personalassistant.feature.task.domain.repository.TaskDraftRepository
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import com.example.personalassistant.feature.task.domain.repository.TaskWorkspaceRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** 草稿、模板和任务根页面状态的本地持久化，共用一份私有偏好文件但各自使用独立 key。 */
@Singleton
class TaskEditorStateStore @Inject constructor(
    @ApplicationContext context: Context,
) : TaskDraftRepository, TaskTemplateRepository, TaskWorkspaceRepository {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun loadDraft(): TaskFormSnapshot? = readObject(KEY_DRAFT)

    override fun saveDraft(draft: TaskFormSnapshot) {
        prefs.edit().putString(KEY_DRAFT, json.encodeToString(draft)).apply()
    }

    override fun clearDraft() {
        prefs.edit().remove(KEY_DRAFT).apply()
    }

    override fun loadAll(): List<TaskTemplate> = readObject(KEY_TEMPLATES) ?: emptyList()

    override fun loadTemplateFields(): TaskTemplateFields =
        readObject<TaskTemplateFields>(KEY_TEMPLATE_FIELDS) ?: TaskTemplateFields()

    override fun saveTemplateFields(fields: TaskTemplateFields) {
        prefs.edit().putString(KEY_TEMPLATE_FIELDS, json.encodeToString(fields)).apply()
    }

    override fun save(template: TaskTemplate): List<TaskTemplate> {
        val current = loadAll()
        val existing = current.firstOrNull { it.name.equals(template.name, ignoreCase = true) }
        val now = System.currentTimeMillis()
        val saved = template.copy(
            id = existing?.id ?: template.id.ifBlank { UUID.randomUUID().toString() },
            name = template.name.trim(),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        val updated = (current.filterNot { it.id == saved.id } + saved)
            .sortedByDescending { it.updatedAt }
        prefs.edit().putString(KEY_TEMPLATES, json.encodeToString(updated)).apply()
        return updated
    }

    override fun delete(id: String): List<TaskTemplate> {
        val updated = loadAll().filterNot { it.id == id }
        prefs.edit().putString(KEY_TEMPLATES, json.encodeToString(updated)).apply()
        return updated
    }

    override fun loadWorkspace(): TaskWorkspaceState = readObject<StoredWorkspace>(KEY_WORKSPACE)
        ?.toDomain()
        ?: TaskWorkspaceState()

    override fun saveWorkspace(state: TaskWorkspaceState) {
        prefs.edit().putString(KEY_WORKSPACE, json.encodeToString(state.toStored())).apply()
    }

    /** 全量重置时清除草稿、模板和任务根页面状态。 */
    fun clearAll(): Boolean {
        return prefs.edit().clear().commit()
    }

    private inline fun <reified T> readObject(key: String): T? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { json.decodeFromString<T>(raw) }.getOrNull()
    }

    private companion object {
        const val PREFS_NAME = "task_editor_state"
        const val KEY_DRAFT = "new_task_draft"
        const val KEY_TEMPLATES = "task_templates"
        const val KEY_TEMPLATE_FIELDS = "task_template_fields"
        const val KEY_WORKSPACE = "task_workspace"
    }
}

@Serializable
private data class StoredWorkspace(
    val viewType: String = "SMART",
    val smartList: String? = SmartList.TODAY.name,
    val listId: Long? = null,
    val category: String? = null,
    val tagId: Long? = null,
    val group: String = ChecklistGroup.NONE.name,
    val sort: String = ChecklistSort.MANUAL.name,
    val expression: StoredExpression? = null,
)

@Serializable
private data class StoredExpression(
    val type: String,
    val text: String? = null,
    val quadrant: String? = null,
    val id: Long? = null,
    val left: StoredExpression? = null,
    val right: StoredExpression? = null,
    val inner: StoredExpression? = null,
)

private fun TaskWorkspaceState.toStored() = StoredWorkspace(
    viewType = when (view) {
        is ChecklistView.Smart -> "SMART"
        is ChecklistView.User -> "USER"
        ChecklistView.Quadrant -> "QUADRANT"
    },
    smartList = (view as? ChecklistView.Smart)?.smartList?.name,
    listId = (view as? ChecklistView.User)?.listId,
    category = filter.category,
    tagId = filter.tagId,
    group = filter.group.name,
    sort = filter.sort.name,
    expression = filter.expression?.toStored(),
)

private fun StoredWorkspace.toDomain(): TaskWorkspaceState {
    val restoredView = when (viewType) {
        "USER" -> listId?.let(ChecklistView::User) ?: ChecklistView.Default
        "QUADRANT" -> ChecklistView.Quadrant
        else -> smartList
            ?.let { name -> SmartList.entries.firstOrNull { it.name == name } }
            ?.let(ChecklistView::Smart)
            ?: ChecklistView.Default
    }
    return TaskWorkspaceState(
        view = restoredView,
        filter = ChecklistFilter(
            category = category,
            tagId = tagId,
            group = ChecklistGroup.entries.firstOrNull { it.name == group } ?: ChecklistGroup.NONE,
            sort = ChecklistSort.entries.firstOrNull { it.name == sort } ?: ChecklistSort.MANUAL,
            expression = expression?.toDomain(),
        ),
    )
}

private fun FilterExpression.toStored(): StoredExpression = when (this) {
    FilterExpression.All -> StoredExpression("ALL")
    FilterExpression.ActiveOnly -> StoredExpression("ACTIVE")
    FilterExpression.CompletedOnly -> StoredExpression("COMPLETED")
    FilterExpression.DueThisWeek -> StoredExpression("DUE_THIS_WEEK")
    FilterExpression.Overdue -> StoredExpression("OVERDUE")
    is FilterExpression.ByCategory -> StoredExpression("CATEGORY", text = categoryName)
    is FilterExpression.ByQuadrant -> StoredExpression("QUADRANT", quadrant = quadrant.name)
    is FilterExpression.ByTag -> StoredExpression("TAG", id = tagId)
    is FilterExpression.And -> StoredExpression("AND", left = left.toStored(), right = right.toStored())
    is FilterExpression.Or -> StoredExpression("OR", left = left.toStored(), right = right.toStored())
    is FilterExpression.Not -> StoredExpression("NOT", inner = inner.toStored())
}

private fun StoredExpression.toDomain(): FilterExpression? = when (type) {
    "ALL" -> FilterExpression.All
    "ACTIVE" -> FilterExpression.ActiveOnly
    "COMPLETED" -> FilterExpression.CompletedOnly
    "DUE_THIS_WEEK" -> FilterExpression.DueThisWeek
    "OVERDUE" -> FilterExpression.Overdue
    "CATEGORY" -> text?.let(FilterExpression::ByCategory)
    "QUADRANT" -> quadrant
        ?.let { name -> TaskQuadrant.entries.firstOrNull { it.name == name } }
        ?.let(FilterExpression::ByQuadrant)
    "TAG" -> id?.let(FilterExpression::ByTag)
    "AND" -> left?.toDomain()?.let { l -> right?.toDomain()?.let { r -> FilterExpression.And(l, r) } }
    "OR" -> left?.toDomain()?.let { l -> right?.toDomain()?.let { r -> FilterExpression.Or(l, r) } }
    "NOT" -> inner?.toDomain()?.let(FilterExpression::Not)
    else -> null
}
