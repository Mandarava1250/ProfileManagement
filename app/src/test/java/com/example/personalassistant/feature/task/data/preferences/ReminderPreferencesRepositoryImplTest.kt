package com.example.personalassistant.feature.task.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class ReminderPreferencesRepositoryImplTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        val file = File(tempFolder.newFolder(), "reminder-${UUID.randomUUID()}.preferences_pb")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `recent offsets keep newest first distinct and limited`() = runBlocking {
        val repo = ReminderPreferencesRepositoryImpl(dataStore)
        assertEquals(emptyList<Int>(), repo.observeRecentOffsets().first())

        repo.recordRecentOffset(5)
        assertEquals(listOf(5), repo.observeRecentOffsets().first())
        assertEquals(
            listOf(1440, 60, 30),
            ReminderPreferencesRepositoryImpl.mergeRecentOffsets(listOf(60, 30, 5), 1440),
        )
        assertEquals(
            listOf(5, 30),
            ReminderPreferencesRepositoryImpl.mergeRecentOffsets(listOf(30, 5), 5),
        )
    }

    @Test
    fun `invalid negative offset is ignored`() = runBlocking {
        val repo = ReminderPreferencesRepositoryImpl(dataStore)
        repo.recordRecentOffset(-1)
        assertEquals(emptyList<Int>(), repo.observeRecentOffsets().first())
    }
}
