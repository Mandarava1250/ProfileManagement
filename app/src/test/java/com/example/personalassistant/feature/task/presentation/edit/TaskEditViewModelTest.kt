package com.example.personalassistant.feature.task.presentation.edit

import androidx.lifecycle.SavedStateHandle
import com.example.personalassistant.core.notification.FakeNotificationPermissionRequester
import com.example.personalassistant.core.storage.ATTACHMENT_PLACEHOLDER
import com.example.personalassistant.core.storage.TaskAttachmentManager
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.feature.task.domain.model.FilterExpression
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskFormSnapshot
import com.example.personalassistant.feature.task.domain.model.TaskTemplate
import com.example.personalassistant.feature.task.domain.model.TaskFilter
import com.example.personalassistant.feature.task.domain.model.TaskSort
import com.example.personalassistant.feature.task.domain.model.TaskWithSubTasks
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import com.example.personalassistant.feature.task.data.repository.FakeTaskCategoryRepository
import com.example.personalassistant.feature.task.data.repository.FakeTagRepository
import com.example.personalassistant.feature.task.data.repository.FakeTaskListRepository
import com.example.personalassistant.feature.task.data.repository.FakeTaskRepository
import com.example.personalassistant.feature.task.domain.repository.TaskRepository
import com.example.personalassistant.feature.task.domain.repository.TaskDraftRepository
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import com.example.personalassistant.feature.task.domain.repository.ReminderPreferencesRepository
import com.example.personalassistant.feature.task.domain.usecase.CancelReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTagUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskListUseCase
import com.example.personalassistant.feature.task.domain.usecase.AddTagToTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase
import com.example.personalassistant.feature.task.domain.usecase.RenameTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpdateTaskCategoryColorUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskListsUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveAllTagsWithCountUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTagsForTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.RemoveTagFromTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskUseCase
import com.example.personalassistant.feature.task.domain.usecase.GetTaskWithSubTasksUseCase
import com.example.personalassistant.feature.task.domain.usecase.ScheduleReminderUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpsertTaskUseCase
import com.example.personalassistant.navigation.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase 5b: TaskEditViewModel 通知权限接线单测。
 *
 * 不引 Mockito —— 沿用项目「Fake 优先」风格：所有 UseCase 手写 Fake。
 * 重点覆盖 save() 的三路分支 + onPermissionResult 的两个方向 + consume 一次性信号。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private object NoopReminderPreferencesRepository : ReminderPreferencesRepository {
        override fun observeRecentOffsets() = flowOf(emptyList<Int>())
        override suspend fun recordRecentOffset(minutes: Int) {}
    }

    // ===== No-op 接口实现（仅满足 super 构造；Fake 子类会 override invoke 不走 super）=====

    private object NoopTaskRepository : TaskRepository {
        override fun observeActive() = MutableStateFlow<List<Task>>(emptyList())
        override fun observeCompleted() = MutableStateFlow<List<Task>>(emptyList())
        override fun observeTaskById(id: Long) = MutableStateFlow<Task?>(null)
        override fun observeStandaloneChecklist() = MutableStateFlow<List<Task>>(emptyList())
        override fun observeSubTasks(parentId: Long) = MutableStateFlow<List<Task>>(emptyList())
        override fun observeTasks(filter: TaskFilter, sort: TaskSort) =
            MutableStateFlow<List<Task>>(emptyList())
        // Phase 6c：FilterExpression 重载
        override fun observeTasks(filter: FilterExpression, sort: TaskSort) =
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

        // Phase 8 Sub-step 3 全局搜索（占位实现 — 这些 VM 测试不关心搜索）
        override fun searchTasks(keyword: String) =
            MutableStateFlow<List<Task>>(emptyList())
    }

    private object NoopReminderScheduler : ReminderScheduler {
        override suspend fun schedule(info: ReminderInfo) {}
        override suspend fun cancel(taskId: Long) {}
        override suspend fun cancelAll() {}
    }

    // ===== Fake UseCase（手写项目风格）=====

    private class FakeGetTaskWithSubTasksUseCase(
        var result: TaskWithSubTasks? = null,
    ) : GetTaskWithSubTasksUseCase(repository = NoopTaskRepository) {
        var calls: Int = 0; private set
        override suspend operator fun invoke(id: Long): TaskWithSubTasks? {
            calls++
            return result
        }
    }

    private class FakeUpsertTaskUseCase(
        private val newRowId: Long = 42L,
    ) : UpsertTaskUseCase(repository = NoopTaskRepository) {
        var calls: Int = 0; private set
        var lastTask: Task? = null; private set
        var lastSubTasks: List<Task>? = null; private set
        override suspend operator fun invoke(task: Task, subTasks: List<Task>): Long {
            calls++
            lastTask = task
            lastSubTasks = subTasks
            return newRowId
        }
    }

    private class FakeDeleteTaskUseCase : DeleteTaskUseCase(repository = NoopTaskRepository) {
        var calls: Int = 0; private set
        override suspend operator fun invoke(task: Task) { calls++ }
    }

    private class FakeScheduleReminderUseCase : ScheduleReminderUseCase(
        scheduler = NoopReminderScheduler,
        isHolidayUseCase = com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase { false },
    ) {
        var calls: Int = 0; private set
        var lastTask: Task? = null; private set
        override suspend operator fun invoke(task: Task) {
            calls++
            lastTask = task
        }
    }

    private class FakeCancelReminderUseCase : CancelReminderUseCase(scheduler = NoopReminderScheduler) {
        var calls: Int = 0; private set
        var lastTaskId: Long? = null; private set
        override suspend operator fun invoke(taskId: Long) {
            calls++
            lastTaskId = taskId
        }
    }

    // ===== Fixture =====

    private lateinit var getTaskUseCase: FakeGetTaskWithSubTasksUseCase
    private lateinit var upsertTaskUseCase: FakeUpsertTaskUseCase
    private lateinit var deleteTaskUseCase: FakeDeleteTaskUseCase
    private lateinit var scheduleReminderUseCase: FakeScheduleReminderUseCase
    private lateinit var cancelReminderUseCase: FakeCancelReminderUseCase
    private lateinit var permissionRequester: FakeNotificationPermissionRequester

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        getTaskUseCase = FakeGetTaskWithSubTasksUseCase()
        upsertTaskUseCase = FakeUpsertTaskUseCase(newRowId = 42L)
        deleteTaskUseCase = FakeDeleteTaskUseCase()
        scheduleReminderUseCase = FakeScheduleReminderUseCase()
        cancelReminderUseCase = FakeCancelReminderUseCase()
        permissionRequester = FakeNotificationPermissionRequester()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun makeViewModel(
        taskId: Long = -1L,
        draftRepository: TaskDraftRepository = FakeTaskDraftRepository(),
        templateRepository: TaskTemplateRepository = FakeTaskTemplateRepository(),
        attachmentManager: TaskAttachmentManager = FakeTaskAttachmentManager(),
    ): TaskEditViewModel {
        val savedState = SavedStateHandle(mapOf(Screen.EditTask.ARG_TASK_ID to taskId))
        val categoryRepository = FakeTaskCategoryRepository()
        // 一个 tag 仓库给两个 use case 共用 —— 否则「建好的标签」和「挂上的标签」
        // 落在两个互不相干的内存里，测试看着像挂上了，其实没有。
        val tagRepository = FakeTagRepository()
        return TaskEditViewModel(
            savedStateHandle = savedState,
            getTaskWithSubTasks = getTaskUseCase,
            upsertTask = upsertTaskUseCase,
            deleteTask = deleteTaskUseCase,
            scheduleReminder = scheduleReminderUseCase,
            cancelReminder = cancelReminderUseCase,
            reminderPreferencesRepository = NoopReminderPreferencesRepository,
            notificationPermissionRequester = permissionRequester,
            observeTaskCategories = ObserveTaskCategoriesUseCase(categoryRepository, FakeTaskRepository()),
            observeTaskLists = ObserveTaskListsUseCase(FakeTaskListRepository()),
            observeAllTags = ObserveAllTagsWithCountUseCase(tagRepository),
            observeTagsForTask = ObserveTagsForTaskUseCase(tagRepository),
            removeTagFromTask = RemoveTagFromTaskUseCase(tagRepository),
            // Phase 34：分类的增删改
            createTaskCategory = CreateTaskCategoryUseCase(categoryRepository),
            renameTaskCategory = RenameTaskCategoryUseCase(categoryRepository),
            deleteTaskCategory = DeleteTaskCategoryUseCase(categoryRepository),
            updateTaskCategoryColor = UpdateTaskCategoryColorUseCase(categoryRepository),
            // Phase 34：标题里的 #标签 / ~清单
            createTag = CreateTagUseCase(tagRepository),
            addTagToTask = AddTagToTaskUseCase(tagRepository),
            createTaskList = CreateTaskListUseCase(FakeTaskListRepository()),
            draftRepository = draftRepository,
            templateRepository = templateRepository,
            attachmentStore = attachmentManager,
        )
    }

    @Test
    fun `new task restores and updates persisted draft`() = runTest(testDispatcher) {
        val draftRepository = FakeTaskDraftRepository(
            TaskFormSnapshot(title = "草稿标题", description = "上次内容"),
        )
        val vm = makeViewModel(draftRepository = draftRepository)

        assertEquals("草稿标题", vm.uiState.value.title)
        assertEquals("上次内容", vm.uiState.value.description)
        vm.onDescriptionChange("继续编辑")
        assertEquals("继续编辑", draftRepository.draft?.description)
        assertEquals(1, draftRepository.saveCount)
    }

    @Test
    fun `clear edit removes draft form and attachments`() = runTest(testDispatcher) {
        val attachment = StoredAttachment("file:///attachments/draft.pdf", "draft.pdf")
        val draftRepository = FakeTaskDraftRepository(
            TaskFormSnapshot(title = "草稿", attachments = listOf(attachment)),
        )
        val attachments = FakeTaskAttachmentManager()
        val vm = makeViewModel(
            draftRepository = draftRepository,
            attachmentManager = attachments,
        )

        vm.clearEdit()
        advanceUntilIdle()

        assertNull(draftRepository.draft)
        assertEquals(1, draftRepository.clearCount)
        assertEquals("", vm.uiState.value.title)
        assertTrue(vm.uiState.value.attachments.isEmpty())
        assertEquals(listOf(attachment.uri), attachments.deleted)
    }

    @Test
    fun `template copies all included fields and independent attachments`() = runTest(testDispatcher) {
        val attachment = StoredAttachment("file:///attachments/current.pdf", "current.pdf")
        val draftRepository = FakeTaskDraftRepository(
            TaskFormSnapshot(
                title = "原草稿",
                dueDate = 123L,
                attachments = listOf(attachment),
            ),
        )
        val template = TaskTemplate(
            id = "t1",
            name = "常用任务",
            content = TaskFormSnapshot(
                title = "模板标题",
                description = "模板描述",
                dueDate = 999L,
                attachments = listOf(StoredAttachment("file:///attachments/other.pdf", "other.pdf")),
            ),
            createdAt = 1L,
            updatedAt = 1L,
        )
        val vm = makeViewModel(
            draftRepository = draftRepository,
            templateRepository = FakeTaskTemplateRepository(mutableListOf(template)),
        )

        vm.applyTemplate("t1")
        advanceUntilIdle()

        assertEquals("模板标题", vm.uiState.value.title)
        assertEquals("模板描述$ATTACHMENT_PLACEHOLDER", vm.uiState.value.description)
        assertEquals(999L, vm.uiState.value.dueDate)
        assertEquals(
            listOf("file:///attachments/other.pdf.copy"),
            vm.uiState.value.attachments.map { it.uri },
        )

        vm.saveAsTemplate("新模板")
        advanceUntilIdle()
        val saved = templateRepositoryTemplates(vm).first { it.name == "新模板" }
        assertEquals(999L, saved.content.dueDate)
        assertEquals(
            listOf("file:///attachments/other.pdf.copy.copy"),
            saved.content.attachments.map { it.uri },
        )
    }

    @Test
    fun `template respects disabled fields and preserves current values when applied`() = runTest(testDispatcher) {
        val attachment = StoredAttachment("file:///attachments/current.pdf", "current.pdf")
        val templateFields = com.example.personalassistant.feature.task.domain.model.TaskTemplateFields(
            dateTime = false,
            attachments = false,
        )
        val templateRepository = FakeTaskTemplateRepository(fields = templateFields)
        val vm = makeViewModel(
            draftRepository = FakeTaskDraftRepository(
                TaskFormSnapshot(
                    title = "当前标题",
                    dueDate = 123L,
                    attachments = listOf(attachment),
                ),
            ),
            templateRepository = templateRepository,
        )

        vm.saveAsTemplate("不记录日期")
        advanceUntilIdle()
        val saved = vm.uiState.value.templates.first { it.name == "不记录日期" }

        assertNull(saved.content.dueDate)
        assertTrue(saved.content.attachments.isEmpty())
        assertFalse(saved.fields.dateTime)
        assertFalse(saved.fields.attachments)

        vm.onTitleChange("模板外标题")
        vm.applyTemplate(saved.id)
        advanceUntilIdle()

        assertEquals("当前标题", vm.uiState.value.title)
        assertEquals(123L, vm.uiState.value.dueDate)
        assertEquals(listOf(attachment), vm.uiState.value.attachments)
    }

    @Test
    fun `legacy draft appends attachment nodes and keyboard deletion removes the matching file`() = runTest(testDispatcher) {
        val first = StoredAttachment("file:///attachments/a.pdf", "a.pdf")
        val second = StoredAttachment("file:///attachments/b.pdf", "b.pdf")
        val manager = FakeTaskAttachmentManager()
        val vm = makeViewModel(
            draftRepository = FakeTaskDraftRepository(
                TaskFormSnapshot(
                    description = "旧描述",
                    attachments = listOf(first, second),
                ),
            ),
            attachmentManager = manager,
        )
        advanceUntilIdle()

        assertEquals(
            "旧描述$ATTACHMENT_PLACEHOLDER$ATTACHMENT_PLACEHOLDER",
            vm.uiState.value.description,
        )

        vm.onDescriptionChange("旧描述$ATTACHMENT_PLACEHOLDER", listOf(1))
        advanceUntilIdle()

        assertEquals(listOf(first), vm.uiState.value.attachments)
        assertEquals("旧描述$ATTACHMENT_PLACEHOLDER", vm.uiState.value.description)
        assertEquals(listOf(second.uri), manager.deleted)
    }

    private fun templateRepositoryTemplates(vm: TaskEditViewModel): List<TaskTemplate> =
        vm.uiState.value.templates

    // ===== Phase 33：自定义分类 / 日程时段 / 所属清单 =====

    @Test
    fun `onCategoryCreate sets the category and closes the sheet`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.toggleCategorySheet()
        vm.onCategoryCreate("  健身  ")
        advanceUntilIdle()

        assertEquals("健身", vm.uiState.value.category)
        assertFalse(vm.uiState.value.showCategorySheet)
        // 新建出来的分类要进候选列表 —— 下次不用重打一遍
        assertTrue(vm.uiState.value.categoryChips.any { it.name == "健身" })
    }

    @Test
    fun `onCategoryCreate ignores blank name`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onCategoryCreate("   ")
        advanceUntilIdle()

        assertNull(vm.uiState.value.category)
    }

    @Test
    fun `amount is saved and invalid amount blocks saving`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onTitleChange("买书")
        vm.onAmountChange("-1")
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.amountError)
        assertFalse(vm.uiState.value.canSave)
        vm.save()
        advanceUntilIdle()
        assertEquals(0, upsertTaskUseCase.calls)

        vm.onAmountChange("12.50")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canSave)
        vm.save()
        advanceUntilIdle()

        assertEquals(1, upsertTaskUseCase.calls)
        assertEquals(12.5, upsertTaskUseCase.lastTask?.amount)
    }

    // ===== Phase 34：自然语言快速输入 / 步骤进度 =====

    @Test
    fun `标题里的日期被解析成截止时间`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onTitleChange("买牛奶 明天")
        advanceUntilIdle()

        val state = vm.uiState.value
        // 解析出了截止时间
        assertNotNull(state.dueDate)
        // 标题本身原样保留（chip 点掉才删）
        assertEquals("买牛奶 明天", state.title)
        // 解析结果里的标题是去掉日期之后的
        assertEquals("买牛奶", state.parsedInput.title)
        assertEquals(1, state.parsedInput.tokens.size)
    }

    @Test
    fun `标题里的标签被解析出来`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onTitleChange("写周报 #Work")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("写周报", state.parsedInput.title)
        assertEquals(1, state.parsedInput.tagTokens.size)
        assertEquals("Work", state.parsedInput.tagTokens.first().name)
    }

    @Test
    fun `点掉 chip 把标题里对应的那一段删掉`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onTitleChange("写周报 #Work")
        advanceUntilIdle()

        val token = vm.uiState.value.parsedInput.tagTokens.first()
        vm.onRemoveParsedToken(token)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("写周报", state.title.trim())
        assertTrue(state.parsedInput.tagTokens.isEmpty())
    }

    @Test
    fun `步骤进度显示为 N over M`() = runTest(testDispatcher) {
        val vm = makeViewModel()

        vm.onNewSubTaskInputChange("第一步")
        vm.addSubTask()
        vm.onNewSubTaskInputChange("第二步")
        vm.addSubTask()
        vm.onNewSubTaskInputChange("第三步")
        vm.addSubTask()
        advanceUntilIdle()

        assertEquals(3, vm.uiState.value.subTaskProgress.total)
        assertEquals(0, vm.uiState.value.subTaskProgress.completed)
        assertEquals("0/3", vm.uiState.value.subTaskProgress.label)

        // 勾掉第一步
        val firstId = vm.uiState.value.subTasks.first().id
        vm.toggleSubTaskComplete(firstId)
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.subTaskProgress.completed)
        assertEquals("1/3", vm.uiState.value.subTaskProgress.label)
    }

    @Test
    fun `onStartAtChange follows start until an end is explicitly set`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        val start = 1_700_000_000_000L
        vm.onStartAtChange(start)
        advanceUntilIdle()

        assertEquals(start, vm.uiState.value.startAt)
        assertEquals(start, vm.uiState.value.endAt)
        assertTrue(vm.uiState.value.hasTimeRange)
    }

    @Test
    fun `schedule selection follows start when end is not customized`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        val start = 1_700_000_000_000L
        vm.onScheduleSelected(due = start, start = start, end = start, hasCustomEndTime = false)
        assertEquals(start, vm.uiState.value.startAt)
        assertEquals(start, vm.uiState.value.endAt)
        assertTrue(!vm.uiState.value.hasCustomEndTime)
    }

    @Test
    fun `schedule selection records a separately changed end`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        val start = 1_700_000_000_000L
        vm.onScheduleSelected(due = start, start = start, end = start + 3_600_000L, hasCustomEndTime = true)
        assertEquals(start + 3_600_000L, vm.uiState.value.endAt)
        assertTrue(vm.uiState.value.hasCustomEndTime)
    }

    @Test
    fun `save persists the time range so the task shows as a schedule block`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onTitleChange("周会")
        val start = 1_700_000_000_000L
        vm.onStartAtChange(start)
        vm.onEndAtChange(start + 3_600_000L)
        advanceUntilIdle()

        vm.save()
        advanceUntilIdle()

        val saved = upsertTaskUseCase.lastTask!!
        assertEquals(start, saved.startAt)
        assertEquals(start + 3_600_000L, saved.endAt)
    }

    @Test
    fun `save drops a half filled time range`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onTitleChange("半截日程")
        vm.onStartAtChange(1_700_000_000_000L)
        vm.onEndAtChange(null)
        advanceUntilIdle()

        vm.save()
        advanceUntilIdle()

        val saved = upsertTaskUseCase.lastTask!!
        assertNull(saved.startAt)
        assertNull(saved.endAt)
    }

    @Test
    fun `onListChange picks the owning list`() = runTest(testDispatcher) {
        val vm = makeViewModel()
        vm.onListChange(7L)
        advanceUntilIdle()

        assertEquals(7L, vm.uiState.value.listId)
    }

    // ===== 测试用例 =====

    @Test
    fun `save() with reminderTime=null does NOT call isGranted and schedules reminder (no-op)`() =
        runTest(testDispatcher) {
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()

            assertEquals(1, upsertTaskUseCase.calls)
            assertEquals(1, scheduleReminderUseCase.calls)
            assertNotNull(scheduleReminderUseCase.lastTask)
            assertEquals("买菜", scheduleReminderUseCase.lastTask?.title)
            assertEquals(0, permissionRequester.isGrantedCalls)
            assertFalse(vm.uiState.value.shouldRequestNotificationPermission)
            assertTrue(vm.uiState.value.isSaved)
        }

    @Test
    fun `save() with reminderTime and permission already granted schedules reminder and skips shouldRequest`() =
        runTest(testDispatcher) {
            permissionRequester.granted = true
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            vm.onReminderChange(System.currentTimeMillis() + 3600_000L)
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()

            assertEquals(1, upsertTaskUseCase.calls)
            assertEquals(1, scheduleReminderUseCase.calls)
            val scheduled = scheduleReminderUseCase.lastTask
            assertEquals(42L, scheduled?.id)
            assertNotNull(scheduled?.reminderTime)
            assertEquals(1, permissionRequester.isGrantedCalls)
            assertFalse(vm.uiState.value.shouldRequestNotificationPermission)
            assertTrue(vm.uiState.value.isSaved)
        }

    @Test
    fun `save() with reminderTime and permission NOT granted waits for result before closing`() =
        runTest(testDispatcher) {
            permissionRequester.granted = false
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            vm.onReminderChange(System.currentTimeMillis() + 3600_000L)
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()

            assertEquals(1, upsertTaskUseCase.calls)
            assertFalse(vm.uiState.value.isSaved)
            assertEquals(1, permissionRequester.isGrantedCalls)
            assertEquals(0, scheduleReminderUseCase.calls)
            assertTrue(vm.uiState.value.shouldRequestNotificationPermission)
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun `onPermissionResult(true) schedules the pending reminder and clears shouldRequest`() =
        runTest(testDispatcher) {
            permissionRequester.granted = false
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            vm.onReminderChange(System.currentTimeMillis() + 3600_000L)
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.shouldRequestNotificationPermission)
            assertEquals(0, scheduleReminderUseCase.calls)

            vm.onPermissionResult(granted = true)
            advanceUntilIdle()

            assertEquals(1, scheduleReminderUseCase.calls)
            val scheduled = scheduleReminderUseCase.lastTask
            assertEquals(42L, scheduled?.id)
            assertNotNull(scheduled?.reminderTime)
            assertFalse(vm.uiState.value.shouldRequestNotificationPermission)
            assertTrue(vm.uiState.value.isSaved)
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun `onPermissionResult(false) sets errorMessage but keeps task saved and does not schedule`() =
        runTest(testDispatcher) {
            permissionRequester.granted = false
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            vm.onReminderChange(System.currentTimeMillis() + 3600_000L)
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.shouldRequestNotificationPermission)
            assertEquals(0, scheduleReminderUseCase.calls)

            vm.onPermissionResult(granted = false)
            advanceUntilIdle()

            assertEquals(1, upsertTaskUseCase.calls)
            assertEquals(0, scheduleReminderUseCase.calls)
            assertTrue(vm.uiState.value.isSaved)
            assertFalse(vm.uiState.value.shouldRequestNotificationPermission)
            val err = vm.uiState.value.errorMessage
            assertNotNull(err)
            assertTrue(
                "errorMessage should mention permission denial: $err",
                err!!.contains("通知权限") || err.contains("不会响铃"),
            )
        }

    @Test
    fun `consumeShouldRequestNotificationPermission clears the one-shot signal`() =
        runTest(testDispatcher) {
            permissionRequester.granted = false
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            vm.onReminderChange(System.currentTimeMillis() + 3600_000L)
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.shouldRequestNotificationPermission)

            vm.consumeShouldRequestNotificationPermission()
            assertFalse(vm.uiState.value.shouldRequestNotificationPermission)
        }

    @Test
    fun `consume then onPermissionResult(true) does not double-schedule`() =
        runTest(testDispatcher) {
            permissionRequester.granted = false
            val vm = makeViewModel()
            vm.onTitleChange("买菜")
            vm.onReminderChange(System.currentTimeMillis() + 3600_000L)
            advanceUntilIdle()

            vm.save()
            advanceUntilIdle()
            vm.consumeShouldRequestNotificationPermission()
            advanceUntilIdle()

            // consume 只清信号，不清 pendingReminderTask —— onPermissionResult 仍能正常调度
            vm.onPermissionResult(granted = true)
            advanceUntilIdle()

            assertEquals(1, scheduleReminderUseCase.calls)
        }
}
