package com.example.personalassistant.feature.task.presentation.components

import com.example.personalassistant.core.ui.theme.DarkSemanticColors
import com.example.personalassistant.core.ui.theme.LightSemanticColors
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskPriorityVisualsTest {
    @Test
    fun lightThemeMapping_usesOneTokenPerPriorityMeaning() {
        assertMapping(
            colors = LightSemanticColors,
            high = LightSemanticColors.priorityHighInk,
            medium = LightSemanticColors.priorityMediumInk,
            blue = LightSemanticColors.priorityBlueInk,
            teal = LightSemanticColors.priorityTealInk,
        )
    }

    @Test
    fun darkThemeMapping_keepsTheSameSemanticGroups() {
        assertMapping(
            colors = DarkSemanticColors,
            high = DarkSemanticColors.priorityHighInk,
            medium = DarkSemanticColors.priorityMediumInk,
            blue = DarkSemanticColors.priorityBlueInk,
            teal = DarkSemanticColors.priorityTealInk,
        )
    }

    private fun assertMapping(
        colors: com.example.personalassistant.core.ui.theme.AppSemanticColors,
        high: androidx.compose.ui.graphics.Color,
        medium: androidx.compose.ui.graphics.Color,
        blue: androidx.compose.ui.graphics.Color,
        teal: androidx.compose.ui.graphics.Color,
    ) {
        assertEquals(high, taskPriorityVisual(TaskPriority.URGENT_IMPORTANT, colors)?.ink)
        assertEquals(medium, taskPriorityVisual(TaskPriority.NOT_URGENT_IMPORTANT, colors)?.ink)
        assertEquals(blue, taskPriorityVisual(TaskPriority.URGENT_NOT_IMPORTANT, colors)?.ink)
        assertEquals(teal, taskPriorityVisual(TaskPriority.NOT_URGENT_NOT_IMPORTANT, colors)?.ink)
        assertNull(taskPriorityVisual(TaskPriority.NONE, colors))
    }
}
