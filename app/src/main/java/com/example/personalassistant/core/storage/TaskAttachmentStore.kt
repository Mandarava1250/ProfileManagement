package com.example.personalassistant.core.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.personalassistant.core.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 任务附件存储：把用户选中的图片或普通文件原样复制到 `filesDir/attachments/`。
 *
 * 与记账图片附件共用同一目录和清理器，但这里不做图片压缩，以保留普通文件的原始内容。
 */
@Singleton
class TaskAttachmentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) : TaskAttachmentManager {
    private val attachmentDir: File
        get() = File(context.filesDir, ATTACHMENT_SUBDIR).apply {
            if (!exists()) mkdirs()
        }

    override suspend fun copyAll(uris: List<Uri>): AttachmentImportResult = withContext(dispatcher) {
        val stored = mutableListOf<StoredAttachment>()
        var failed = 0
        uris.forEach { uri ->
            val copied = copyOne(uri)
            if (copied == null) failed++ else stored += copied
        }
        AttachmentImportResult(stored = stored, failedCount = failed)
    }

    override suspend fun copyStored(attachments: List<StoredAttachment>): AttachmentImportResult =
        withContext(dispatcher) {
            val stored = mutableListOf<StoredAttachment>()
            var failed = 0
            attachments.forEach { attachment ->
                val source = runCatching { File(Uri.parse(attachment.uri).path ?: "") }.getOrNull()
                if (source == null || !source.isFile) {
                    failed++
                } else {
                    val extension = source.name.substringAfterLast('.', "")
                        .takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) }
                        ?.let { ".$it" }
                        .orEmpty()
                    val target = File(attachmentDir, "${UUID.randomUUID()}$extension")
                    val copied = runCatching {
                        source.inputStream().use { input -> target.outputStream().use(input::copyTo) }
                        StoredAttachment(
                            uri = Uri.fromFile(target).toString(),
                            displayName = attachment.displayName,
                            mimeType = attachment.mimeType,
                            sizeBytes = target.length(),
                        )
                    }.getOrNull()
                    if (copied == null) {
                        if (target.exists()) target.delete()
                        failed++
                    } else {
                        stored += copied
                    }
                }
            }
            AttachmentImportResult(stored = stored, failedCount = failed)
        }

    override suspend fun delete(uriString: String) = withContext(dispatcher) {
        deleteFileInsideDir(uriString, attachmentDir)
        Unit
    }

    override suspend fun deleteAll(attachments: List<StoredAttachment>) {
        attachments.forEach { delete(it.uri) }
    }

    private fun copyOne(uri: Uri): StoredAttachment? {
        val originalName = queryDisplayName(uri) ?: "附件"
        val extension = originalName.substringAfterLast('.', "")
            .takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) }
            ?.let { ".$it" }
            .orEmpty()
        val target = File(attachmentDir, "${UUID.randomUUID()}$extension")
        val partial = File(attachmentDir, "${target.name}.part")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                partial.outputStream().use(input::copyTo)
            } ?: return null
            if (!partial.renameTo(target)) return null
            StoredAttachment(
                uri = Uri.fromFile(target).toString(),
                displayName = originalName,
                mimeType = context.contentResolver.getType(uri),
                sizeBytes = target.length(),
            )
        } catch (_: Exception) {
            null
        } finally {
            if (partial.exists()) partial.delete()
            if (partial.exists() && target.exists()) target.delete()
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index < 0) null else cursor.getString(index)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
}
