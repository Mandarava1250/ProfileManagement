package com.example.personalassistant.feature.task.presentation

import com.example.personalassistant.feature.task.domain.model.TaskTemplateField
import com.example.personalassistant.feature.task.presentation.edit.FakeTaskTemplateRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskTemplateSettingsViewModelTest {

    @Test
    fun togglesAndPersistsTemplateFieldSettings() {
        val repository = FakeTaskTemplateRepository()
        val viewModel = TaskTemplateSettingsViewModel(repository)

        assertTrue(repository.fields.attachments)
        viewModel.setIncluded(TaskTemplateField.ATTACHMENTS, false)

        assertFalse(viewModel.fields.value.attachments)
        assertFalse(repository.fields.attachments)
        assertTrue(viewModel.fields.value.dateTime)
    }
}
