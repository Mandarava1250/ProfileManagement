package com.example.personalassistant.feature.task.presentation.edit

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import android.net.Uri
import com.example.personalassistant.core.storage.AttachmentImportResult
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.TaskAttachmentManager
import com.example.personalassistant.core.notification.FakeNotificationPermissionRequester
import com.example.personalassistant.feature.task.domain.model.FilterExpression
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.TaskFilter
import com.example.personalassistant.feature.task.domain.model.TaskList
import com.example.personalassistant.feature.task.domain.model.TaskListWithCount
import com.example.personalassistant.feature.task.domain.model.TaskSort
import com.example.personalassistant.feature.task.domain.model.TaskWithSubTasks
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.task.domain.repository.TaskListRepository
import com.example.personalassistant.feature.task.domain.repository.TaskCategoryRepository
import com.example.personalassistant.feature.task.domain.repository.TagRepository
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.repository.TaskDraftRepository
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import com.example.personalassistant.feature.task.domain.repository.ReminderPreferencesRepository
import com.example.personalassistant.feature.task.domain.usecase.CancelReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTagUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskListUseCase
import com.example.personalassistant.feature.task.domain.usecase.AddTagToTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.GetTaskWithSubTasksUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskListsUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveAllTagsWithCountUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTagsForTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.RemoveTagFromTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.RenameTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.ScheduleReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpdateTaskCategoryColorUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpsertTaskUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test

/**
 * Phase 5b: TaskEditScreen Compose UI 接线测试（androidTest/instrumented）。
 *
 * 目标：验证 VM.shouldRequestNotificationPermission=true 时 Composable 渲染稳定
 * + 验证 ViewModel.consumeShouldRequestNotificationPermission() 在 LaunchedEffect 触发后被调。
 *
 * 设计：fork [TaskEditViewModel] 子类 [FakeTaskEditViewModel] 直接喂初始 state。
 * 不用 Hilt —— 避开 HiltAndroidTest + Robolectric 的复杂配置。
 */
class TaskEditScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private object NoopReminderPreferencesRepository : ReminderPreferencesRepository {
        override fun observeRecentOffsets() = flowOf(emptyList<Int>())
        override suspend fun recordRecentOffset(minutes: Int) {}
    }

    // ===== No-op 接口实现 =====

    private object NoopTaskRepository : TaskRepository {
        override fun observeActive() = MutableStateFlow<List<Task>>(emptyList())
        override fun observeCompleted() = MutableStateFlow<List<Task>>(emptyList())
        override fun observeTaskById(id: Long) = MutableStateFlow<Task?>(null)
        override fun observeStandaloneChecklist() = MutableStateFlow<List<Task>>(emptyList())
        override fun observeSubTasks(parentId: Long) = MutableStateFlow<List<Task>>(emptyList())
        override fun observeTasks(filter: TaskFilter, sort: TaskSort) =
            MutableStateFlow<List<Task>>(emptyList())
        override fun observeTasks(filter: FilterExpression, sort: TaskSort): Flow<List<Task>> =
            MutableStateFlow<List<Task>>(emptyList())
        override suspend fun getTaskWithSubTasks(id: Long): TaskWithSubTasks? = null
        override suspend fun upsertTask(task: Task, subTasks: List<Task>): Long = -1L
        override suspend fun deleteTask(task: Task) {}
        override suspend fun toggleTaskComplete(id: Long, completed: Boolean) {}
        override suspend fun toggleSubTaskComplete(id: Long, completed: Boolean) {}
        override suspend fun addStandaloneSubTask(title: String): Long = -1L
        override suspend fun addSubTaskToTask(parentId: Long, title: String): Long = -1L
        override suspend fun deleteSubTask(subTask: Task) {}
        override suspend fun reorderTasks(orderedIds: List<Long>) {}
        override fun searchTasks(keyword: String): Flow<List<Task>> =
            MutableStateFlow<List<Task>>(emptyList())
    }

    /**
     * Phase 33：新建任务页要能选所属清单 → VM 多了一个 ObserveTaskListsUseCase 依赖。
     * 这里给一个空实现的仓库（androidTest 看不到 src/test 里的 FakeTaskListRepository）。
     */
    private object NoopTaskListRepository : TaskListRepository {
        override fun observeListsWithPendingCount(): Flow<List<TaskListWithCount>> =
            MutableStateFlow<List<TaskListWithCount>>(emptyList())
        override suspend fun getList(id: Long): TaskList? = null
        override suspend fun createList(displayName: String, colorHex: Long, iconKey: String): Long = -1L
        override suspend fun renameList(id: Long, displayName: String) {}
        override suspend fun updateAppearance(id: Long, colorHex: Long?, iconKey: String?) {}
        override suspend fun deleteListAndHandleTasks(id: Long, moveTasksToInbox: Boolean): Int = 0
        override suspend fun setArchived(id: Long, archived: Boolean) {}
        override suspend fun reorderLists(orderedIds: List<Long>) {}
        override suspend fun moveTasksToList(toListId: Long, taskIds: List<Long>): Int = 0
        override fun searchTaskLists(keyword: String): Flow<List<TaskList>> =
            MutableStateFlow<List<TaskList>>(emptyList())
    }

    private object NoopReminderScheduler : ReminderScheduler {
        override suspend fun schedule(info: ReminderInfo) {}
        override suspend fun cancel(taskId: Long) {}
        override suspend fun cancelAll() {}
    }

    /**
     * Phase 34: categories now live in their own table, so the ViewModel takes a
     * TaskCategoryRepository. androidTest cannot see the src/test Fake, so this is
     * a local no-op implementation.
     */
    private object NoopTaskCategoryRepository : TaskCategoryRepository {
        override fun observeAll(): Flow<List<TaskCategory>> =
            MutableStateFlow<List<TaskCategory>>(emptyList())
        override suspend fun findById(id: Long): TaskCategory? = null
        override suspend fun findByName(name: String): TaskCategory? = null
        override suspend fun create(category: TaskCategory): TaskCategory? = null
        override suspend fun rename(id: Long, newName: String): TaskCategory? = null
        override suspend fun updateColor(id: Long, colorHex: Long): Boolean = false
        override suspend fun delete(id: Long): Boolean = false
    }

    /**
     * Phase 34: the ViewModel now also takes tag use cases (title quick input `#Work`).
     * androidTest cannot see the src/test Fake, so this is a local no-op implementation.
     */
    private object NoopTagRepository : TagRepository {
        override fun observeAllTags(): Flow<List<Tag>> =
            MutableStateFlow<List<Tag>>(emptyList())
        override fun observeAllTagsWithCount(): Flow<List<Tag>> =
            MutableStateFlow<List<Tag>>(emptyList())
        override fun observeTagsForTask(taskId: Long): Flow<List<Tag>> =
            MutableStateFlow<List<Tag>>(emptyList())
        override fun searchTags(keyword: String): Flow<List<Tag>> =
            MutableStateFlow<List<Tag>>(emptyList())
        override suspend fun createTag(displayName: String, colorHex: Long): Tag =
            Tag(nameNormalized = displayName, displayName = displayName, colorHex = colorHex)
        override suspend fun deleteTag(id: Long) {}
        override suspend fun addTagToTask(taskId: Long, tagId: Long) {}
        override suspend fun removeTagFromTask(taskId: Long, tagId: Long) {}
    }

    private class NoopGetTask : GetTaskWithSubTasksUseCase(repository = NoopTaskRepository) {
        override suspend operator fun invoke(id: Long): TaskWithSubTasks? = null
    }
    private class NoopUpsertTask : UpsertTaskUseCase(repository = NoopTaskRepository) {
        override suspend operator fun invoke(task: Task, subTasks: List<Task>): Long = -1L
    }
    private class NoopDeleteTask : DeleteTaskUseCase(repository = NoopTaskRepository) {
        override suspend operator fun invoke(task: Task) {}
    }
    // Phase 8 Sub-step 7：ScheduleReminderUseCase 新增 isHolidayUseCase 依赖。
    // IsHolidayUseCase 是 fun interface，直接给常量 false stub，
    // 与 JVM 侧 TaskEditViewModelTest 同写法，保持「不避让」的原测试语义。
    private class NoopScheduleReminder : ScheduleReminderUseCase(
        scheduler = NoopReminderScheduler,
        isHolidayUseCase = com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase { false },
    ) {
        override suspend operator fun invoke(task: Task) {}
    }
    private class NoopCancelReminder : CancelReminderUseCase(scheduler = NoopReminderScheduler) {
        override suspend operator fun invoke(taskId: Long) {}
    }

    /**
     * Phase 5b: 暴露 init 钩子直接喂 state。
     * 利用 protected `_uiState` 直接覆写初始值。
     */
    private class FakeTaskEditViewModel(
        initialState: TaskEditUiState,
    ) : TaskEditViewModel(
        savedStateHandle = SavedStateHandle(),
        getTaskWithSubTasks = NoopGetTask(),
        upsertTask = NoopUpsertTask(),
        deleteTask = NoopDeleteTask(),
        scheduleReminder = NoopScheduleReminder(),
        cancelReminder = NoopCancelReminder(),
        reminderPreferencesRepository = NoopReminderPreferencesRepository,
        notificationPermissionRequester = FakeNotificationPermissionRequester(),
        observeTaskCategories = ObserveTaskCategoriesUseCase(NoopTaskCategoryRepository, NoopTaskRepository),
        observeTaskLists = ObserveTaskListsUseCase(NoopTaskListRepository),
        observeAllTags = ObserveAllTagsWithCountUseCase(NoopTagRepository),
        observeTagsForTask = ObserveTagsForTaskUseCase(NoopTagRepository),
        removeTagFromTask = RemoveTagFromTaskUseCase(NoopTagRepository),
        // Phase 34: category create / rename / delete / recolor
        createTaskCategory = CreateTaskCategoryUseCase(NoopTaskCategoryRepository),
        renameTaskCategory = RenameTaskCategoryUseCase(NoopTaskCategoryRepository),
        deleteTaskCategory = DeleteTaskCategoryUseCase(NoopTaskCategoryRepository),
        updateTaskCategoryColor = UpdateTaskCategoryColorUseCase(NoopTaskCategoryRepository),
        // Phase 34: title quick input (tags / lists)
        createTag = CreateTagUseCase(NoopTagRepository),
        addTagToTask = AddTagToTaskUseCase(NoopTagRepository),
        createTaskList = CreateTaskListUseCase(NoopTaskListRepository),
        draftRepository = NoopTaskDraftRepository,
        templateRepository = NoopTaskTemplateRepository,
        attachmentStore = NoopTaskAttachmentManager,
    ) {
        init {
            _uiState.value = initialState
        }

        /** 暴露计数器供测试断言 LaunchedEffect 触发了 consume。 */
        var consumeCalls: Int = 0; private set
        override fun consumeShouldRequestNotificationPermission() {
            consumeCalls++
            super.consumeShouldRequestNotificationPermission()
        }
    }

    private object NoopTaskDraftRepository : TaskDraftRepository {
        override fun loadDraft(): TaskFormSnapshot? = null
        override fun saveDraft(draft: TaskFormSnapshot) = Unit
        override fun clearDraft() = Unit
    }

    private object NoopTaskTemplateRepository : TaskTemplateRepository {
        override fun loadAll(): List<TaskTemplate> = emptyList()
        override fun loadTemplateFields(): TaskTemplateFields = TaskTemplateFields()
        override fun saveTemplateFields(fields: TaskTemplateFields) = Unit
        override fun save(template: TaskTemplate): List<TaskTemplate> = listOf(template)
        override fun delete(id: String): List<TaskTemplate> = emptyList()
    }

    private object NoopTaskAttachmentManager : TaskAttachmentManager {
        override suspend fun copyAll(uris: List<Uri>): AttachmentImportResult =
            AttachmentImportResult(emptyList(), 0)

        override suspend fun copyStored(attachments: List<StoredAttachment>): AttachmentImportResult =
            AttachmentImportResult(emptyList(), 0)

        override suspend fun delete(uriString: String) = Unit

        override suspend fun deleteAll(attachments: List<StoredAttachment>) = Unit
    }

    @Test
    fun when_shouldRequestPermission_false_then_composable_renders_without_crashing() {
        val fakeVm = FakeTaskEditViewModel(
            initialState = TaskEditUiState(
                isNew = true,
                isLoading = false,
                shouldRequestNotificationPermission = false,
            ),
        )
        composeTestRule.setContent {
            TaskEditScreen(
                taskId = -1L,
                onBack = {},
                viewModel = fakeVm,
            )
        }
        composeTestRule.onNodeWithText("新建任务").assertIsDisplayed()
        composeTestRule.onNodeWithText("标题").assertExists()
        composeTestRule.onNodeWithText("描述").assertExists()
        composeTestRule.onNodeWithContentDescription("日期与时间").assertExists()
        composeTestRule.onNodeWithContentDescription("优先级").assertExists()
        composeTestRule.onNodeWithContentDescription("清单").assertExists()
        composeTestRule.onNodeWithContentDescription("更多").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("模板").assertExists()
        composeTestRule.onNodeWithText("清除编辑").assertExists()
        composeTestRule.onNodeWithText("附件").assertExists()
        composeTestRule.onNodeWithText("任务属性").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("分类").assertExists()
        composeTestRule.onNodeWithText("提醒").assertExists()
        assert(fakeVm.consumeCalls == 0) {
            "consumeCalls should be 0 but was ${fakeVm.consumeCalls}"
        }
    }

    @Test
    fun modalMoreMenuInvokesFullScreenAndSettings() {
        val fakeVm = FakeTaskEditViewModel(
            initialState = TaskEditUiState(
                isNew = true,
                isLoading = false,
            ),
        )
        var openedFullScreen = false
        var openedSettings = false
        composeTestRule.setContent {
            TaskEditScreen(
                taskId = -1L,
                onBack = {},
                inModalSheet = true,
                viewModel = fakeVm,
                onOpenFullScreen = { openedFullScreen = true },
                onOpenSettings = { openedSettings = true },
            )
        }

        composeTestRule.onNodeWithContentDescription("更多").performClick()
        composeTestRule.onNodeWithText("全屏").performClick()
        assert(openedFullScreen) { "全屏入口未调用回调" }

        composeTestRule.onNodeWithContentDescription("更多").performClick()
        composeTestRule.onNodeWithText("设置").performClick()
        assert(openedSettings) { "设置入口未调用回调" }
    }

    @Test
    fun when_shouldRequestPermission_true_then_LaunchedEffect_consumes_signal() {
        val fakeVm = FakeTaskEditViewModel(
            initialState = TaskEditUiState(
                isNew = true,
                isLoading = false,
                shouldRequestNotificationPermission = true,
            ),
        )
        composeTestRule.setContent {
            TaskEditScreen(
                taskId = -1L,
                onBack = {},
                viewModel = fakeVm,
            )
        }
        composeTestRule.waitForIdle()
        assert(fakeVm.consumeCalls >= 1) {
            "consumeCalls should be >= 1 but was ${fakeVm.consumeCalls}"
        }
        assert(!fakeVm.uiState.value.shouldRequestNotificationPermission) {
            "shouldRequestNotificationPermission should be false after consume"
        }
    }
}
