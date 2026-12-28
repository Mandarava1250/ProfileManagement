package com.example.personalassistant.core.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 已复制到应用私有目录的附件元数据。 */
@Serializable
data class StoredAttachment(
    val uri: String,
    val displayName: String,
    val mimeType: String? = null,
    val sizeBytes: Long = 0L,
)

/** 附件 JSON 的唯一编解码入口；数据库、草稿和备份共用，避免三处字段口径漂移。 */
object StoredAttachmentCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(attachments: List<StoredAttachment>): String =
        json.encodeToString(attachments)

    fun encodeOrNull(attachments: List<StoredAttachment>): String? =
        attachments.takeIf { it.isNotEmpty() }?.let(::encode)

    fun decode(raw: String?): List<StoredAttachment> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<StoredAttachment>>(raw) }
            .getOrDefault(emptyList())
    }

    /** 备份路径换算用；原文损坏时原样返回，避免把可诊断数据悄悄清空。 */
    fun rewriteUris(raw: String?, transform: (String) -> String?): String? {
        if (raw.isNullOrBlank()) return raw
        val decoded = runCatching {
            json.decodeFromString<List<StoredAttachment>>(raw)
        }.getOrNull() ?: return raw
        val rewritten = decoded.mapNotNull { attachment ->
            transform(attachment.uri)?.let { attachment.copy(uri = it) }
        }
        return encodeOrNull(rewritten)
    }
}

/** 一次批量复制结果；失败数量用于向用户说明哪些附件没有加入。 */
data class AttachmentImportResult(
    val stored: List<StoredAttachment>,
    val failedCount: Int,
)

interface TaskAttachmentManager {
    suspend fun copyAll(uris: List<android.net.Uri>): AttachmentImportResult
    suspend fun copyStored(attachments: List<StoredAttachment>): AttachmentImportResult
    suspend fun delete(uriString: String)
    suspend fun deleteAll(attachments: List<StoredAttachment>)
}
