package com.example.personalassistant.feature.task.data.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.feature.task.domain.model.ChecklistFilter
import com.example.personalassistant.feature.task.domain.model.ChecklistSort
import com.example.personalassistant.feature.task.domain.model.ChecklistView
import com.example.personalassistant.feature.task.domain.model.FilterExpression
import com.example.personalassistant.feature.task.domain.model.SmartList
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.model.TaskWorkspaceState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskEditorStateStoreTest {
    private lateinit var store: TaskEditorStateStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        store = TaskEditorStateStore(context)
        store.clearAll()
    }

    @After
    fun tearDown() {
        store.clearAll()
    }

    @Test
    fun persistsDraftTemplatesAndWorkspace(): Unit {
        val draft = TaskFormSnapshot(
            title = "继续编辑",
            priority = TaskPriority.URGENT_IMPORTANT,
            attachments = listOf(
                StoredAttachment("file:///attachments/a.pdf", "a.pdf", "application/pdf", 12L),
            ),
        )
        store.saveDraft(draft)
        assertEquals(draft, store.loadDraft())

        val template = TaskTemplate(
            id = "t1",
            name = "常用",
            content = draft.copy(attachments = emptyList()),
            createdAt = 1L,
            updatedAt = 1L,
        )
        store.save(template)
        val replaced = store.save(template.copy(id = "t2", content = draft.copy(title = "更新")))
        assertEquals(1, replaced.size)
        assertEquals("t1", replaced.single().id)
        assertEquals("更新", replaced.single().content.title)

        val templateFields = TaskTemplateFields(attachments = false, dateTime = false)
        store.saveTemplateFields(templateFields)
        assertEquals(templateFields, store.loadTemplateFields())

        val workspace = TaskWorkspaceState(
            view = ChecklistView.Smart(SmartList.ALL),
            filter = ChecklistFilter(
                group = com.example.personalassistant.feature.task.domain.model.ChecklistGroup.BY_CATEGORY,
                sort = ChecklistSort.PRIORITY,
                expression = FilterExpression.And(
                    FilterExpression.DueThisWeek,
                    FilterExpression.Not(FilterExpression.ByCategory("已完成")),
                ),
            ),
        )
        store.saveWorkspace(workspace)
        assertEquals(workspace, store.loadWorkspace())

        store.clearDraft()
        assertNull(store.loadDraft())
        assertNotNull(store.loadAll().singleOrNull())
    }
}
