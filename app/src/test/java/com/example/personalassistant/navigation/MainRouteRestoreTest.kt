package com.example.personalassistant.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainRouteRestoreTest {

    @Test
    fun restoresOnlyRootModulesNotTransientSubpages() {
        assertTrue(isTopLevelRoute(BottomTab.Tasks.screen.route))
        assertTrue(isTopLevelRoute(Screen.CalendarDay.route))
        assertTrue(isTopLevelRoute(Screen.Settings.route))

        assertFalse(isTopLevelRoute(Screen.EditTask.build(42L)))
        assertFalse(isTopLevelRoute(Screen.DetailTask.build(42L)))
        assertFalse(isTopLevelRoute(Screen.TaskSearch.route))
        assertFalse(isTopLevelRoute(Screen.TaskTemplateSettings.route))
        listOf(
            Screen.TaskModuleSettings,
            Screen.FinanceModuleSettings,
            Screen.CalendarModuleSettings,
            Screen.HabitModuleSettings,
            Screen.MeModuleSettings,
            Screen.AppSettings,
        ).forEach { assertFalse(isTopLevelRoute(it.route)) }
    }
}
