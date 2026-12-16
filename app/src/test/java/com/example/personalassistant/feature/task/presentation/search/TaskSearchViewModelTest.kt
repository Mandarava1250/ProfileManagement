package com.example.personalassistant.feature.task.presentation.search

import com.example.personalassistant.feature.task.data.repository.FakeTaskRepository
import com.example.personalassistant.feature.task.domain.model.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase 34: [TaskSearchViewModel] unit tests.
 *
 * Covers:
 * 1. empty query short-circuits (no search, no results)
 * 2. typing a keyword returns matching tasks after the debounce window
 * 3. results come back newest-updated first
 * 4. clearQuery() resets the query
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TaskSearchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var repo: FakeTaskRepository
    private lateinit var vm: TaskSearchViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        repo = FakeTaskRepository()
        vm = TaskSearchViewModel(repo)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `empty query short-circuits and returns no results`() = runTest(testDispatcher) {
        repo.setTasks(listOf(task(id = 1L, title = "买牛奶")))

        val state = vm.uiState.first { !it.isLoading }

        assertFalse(state.hasQuery)
        assertTrue(state.results.isEmpty())
    }

    @Test
    fun `typing a keyword returns matching tasks`() = runTest(testDispatcher) {
        repo.setTasks(
            listOf(
                task(id = 1L, title = "买牛奶"),
                task(id = 2L, title = "写周报"),
            )
        )

        vm.onQueryChange("牛奶")
        advanceUntilIdle()

        val state = vm.uiState.first { it.results.isNotEmpty() }
        assertEquals(1, state.results.size)
        assertEquals("买牛奶", state.results.first().title)
    }

    @Test
    fun `results are sorted newest-updated first`() = runTest(testDispatcher) {
        repo.setTasks(
            listOf(
                task(id = 1L, title = "牛奶", updatedAt = 1_000L),
                task(id = 2L, title = "牛奶", updatedAt = 3_000L),
                task(id = 3L, title = "牛奶", updatedAt = 2_000L),
            )
        )

        vm.onQueryChange("牛奶")
        advanceUntilIdle()

        val state = vm.uiState.first { it.results.size == 3 }
        assertEquals(listOf(2L, 3L, 1L), state.results.map { it.id })
    }

    @Test
    fun `clearQuery resets the query and empties the results`() = runTest(testDispatcher) {
        repo.setTasks(listOf(task(id = 1L, title = "买牛奶")))

        vm.onQueryChange("牛奶")
        advanceUntilIdle()
        vm.uiState.first { it.results.isNotEmpty() }

        vm.clearQuery()
        advanceUntilIdle()

        val state = vm.uiState.first { !it.hasQuery }
        assertEquals("", state.query)
        assertTrue(state.results.isEmpty())
    }

    private fun task(id: Long, title: String, updatedAt: Long = 1_000L) = Task(
        id = id,
        title = title,
        updatedAt = updatedAt,
    )
}
