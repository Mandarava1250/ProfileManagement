package com.example.personalassistant.feature.task.presentation

import androidx.lifecycle.ViewModel
import com.example.personalassistant.feature.task.domain.model.TaskTemplateField
import com.example.personalassistant.feature.task.domain.model.TaskTemplateFields
import com.example.personalassistant.feature.task.domain.model.with
import com.example.personalassistant.feature.task.domain.repository.TaskTemplateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class TaskTemplateSettingsViewModel @Inject constructor(
    private val repository: TaskTemplateRepository,
) : ViewModel() {
    private val _fields = MutableStateFlow(repository.loadTemplateFields())
    val fields: StateFlow<TaskTemplateFields> = _fields.asStateFlow()

    fun setIncluded(field: TaskTemplateField, enabled: Boolean) {
        val updated = _fields.value.with(field, enabled)
        repository.saveTemplateFields(updated)
        _fields.value = updated
    }
}
