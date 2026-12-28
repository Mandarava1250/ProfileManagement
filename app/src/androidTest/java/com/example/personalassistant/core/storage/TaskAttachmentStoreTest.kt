package com.example.personalassistant.core.storage

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.share.ShareLauncher
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskAttachmentStoreTest {
    @Test
    fun copiesOrdinaryFileIntoPrivateStorageAndDeletesIt(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(context.cacheDir, "share").apply { mkdirs() }
        val source = File(sourceDir, "test-${UUID.randomUUID()}.txt")
        val content = "任务附件内容".toByteArray()
        source.writeBytes(content)
        val sourceUri = FileProvider.getUriForFile(
            context,
            ShareLauncher.fileProviderAuthority(context),
            source,
        )
        val store = TaskAttachmentStore(context, Dispatchers.IO)

        val result = store.copyAll(listOf(sourceUri))
        source.delete()

        assertEquals(1, result.stored.size)
        assertEquals(0, result.failedCount)
        val stored = result.stored.single()
        val storedFile = File(Uri.parse(stored.uri).path!!)
        assertTrue(storedFile.isFile)
        assertArrayEquals(content, storedFile.readBytes())

        val secondCopy = store.copyStored(result.stored)
        assertEquals(1, secondCopy.stored.size)
        val secondFile = File(Uri.parse(secondCopy.stored.single().uri).path!!)
        assertTrue(secondFile.isFile)
        assertArrayEquals(content, secondFile.readBytes())
        assertTrue(secondFile.absolutePath != storedFile.absolutePath)

        store.delete(stored.uri)
        assertFalse(storedFile.exists())
        store.deleteAll(secondCopy.stored)
        assertFalse(secondFile.exists())
    }
}
