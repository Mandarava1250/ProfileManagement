package com.example.personalassistant.feature.task.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.TaskCategory
import com.example.personalassistant.feature.task.domain.model.TaskListWithCount
import com.example.personalassistant.feature.task.domain.usecase.CreateTagUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.CreateTaskListUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTagUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.DeleteTaskListUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveAllTagsWithCountUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase
import com.example.personalassistant.feature.task.domain.usecase.ObserveTaskListsUseCase
import com.example.personalassistant.feature.task.domain.usecase.RenameTaskCategoryUseCase
import com.example.personalassistant.feature.task.domain.usecase.RenameTaskListUseCase
import com.example.personalassistant.feature.task.domain.usecase.UpdateTaskCategoryColorUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 任务模块设置里统一管理任务分类、标签与清单。 */
@HiltViewModel
class TaskContentSettingsViewModel @Inject constructor(
    private val observeTaskCategories: ObserveTaskCategoriesUseCase,
    private val createTaskCategory: CreateTaskCategoryUseCase,
    private val renameTaskCategory: RenameTaskCategoryUseCase,
    private val deleteTaskCategory: DeleteTaskCategoryUseCase,
    private val updateTaskCategoryColor: UpdateTaskCategoryColorUseCase,
    observeAllTags: ObserveAllTagsWithCountUseCase,
    private val createTagUseCase: CreateTagUseCase,
    private val deleteTagUseCase: DeleteTagUseCase,
    observeTaskLists: ObserveTaskListsUseCase,
    private val createTaskList: CreateTaskListUseCase,
    private val renameTaskList: RenameTaskListUseCase,
    private val deleteTaskList: DeleteTaskListUseCase,
) : ViewModel() {

    val categories: StateFlow<List<TaskCategory>> = observeTaskCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tags: StateFlow<List<Tag>> = observeAllTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val lists: StateFlow<List<TaskListWithCount>> = observeTaskLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    fun createCategory(name: String, colorHex: Long) {
        viewModelScope.launch {
            runContentAction("新建分类") {
                val created = createTaskCategory(name.trim(), colorHex)
                if (created == null) _message.value = "已存在同名分类：${name.trim()}"
            }
        }
    }

    fun renameCategory(id: Long, name: String) {
        viewModelScope.launch {
            runContentAction("重命名分类") {
                val renamed = renameTaskCategory(id, name.trim())
                if (renamed == null) _message.value = "已存在同名分类：${name.trim()}"
            }
        }
    }

    fun deleteCategory(id: Long) {
        viewModelScope.launch {
            runContentAction("删除分类") {
                if (!deleteTaskCategory(id)) _message.value = "内置分类不可删除"
            }
        }
    }

    fun changeCategoryColor(id: Long, colorHex: Long) {
        viewModelScope.launch {
            runContentAction("修改分类颜色") { updateTaskCategoryColor(id, colorHex) }
        }
    }

    fun createTag(name: String, colorHex: Long) {
        viewModelScope.launch {
            runContentAction("新建标签") { createTagUseCase(name.trim(), colorHex) }
        }
    }

    fun deleteTag(id: Long) {
        viewModelScope.launch {
            runContentAction("删除标签") { deleteTagUseCase(id) }
        }
    }

    fun createList(name: String) {
        viewModelScope.launch {
            runContentAction("新建清单") { createTaskList(name.trim()) }
        }
    }

    fun renameList(id: Long, name: String) {
        viewModelScope.launch {
            runContentAction("重命名清单") { renameTaskList(id, name.trim()) }
        }
    }

    fun deleteList(id: Long) {
        viewModelScope.launch {
            runContentAction("删除清单") {
                deleteTaskList(id, DeleteTaskListUseCase.DeleteStrategy.MOVE_TASKS_TO_INBOX)
            }
        }
    }

    private suspend fun runContentAction(action: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            _message.value = "$action 失败：${t.message ?: "请重试"}"
        }
    }
}
