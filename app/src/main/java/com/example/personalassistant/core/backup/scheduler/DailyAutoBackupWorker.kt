package com.example.personalassistant.core.backup.scheduler

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.personalassistant.core.backup.crypto.BackupEncryption
import com.example.personalassistant.core.backup.crypto.BackupPassphraseStore
import com.example.personalassistant.core.backup.exporter.BackupExporter
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupExportOutcome
import com.example.personalassistant.core.backup.model.BackupFormatVersion
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.serializer.BackupSerializer
import com.example.personalassistant.core.utils.NotificationHelper
import com.example.personalassistant.feature.settings.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

/**
 * Phase 8 Sub-step 4：每日自动备份 Worker
 *
 * 调度入口：
 * - [com.example.personalassistant.core.backup.di.BackupModule.scheduleDailyAutoBackup] 首次调度（用户开启开关时）
 * - [com.example.personalassistant.core.backup.di.BackupModule.cancelAutoBackup] 取消调度（用户关闭开关时）
 *
 * 执行流程：
 * 1. 从 [SettingsRepository] 读出 folderUri 和 autoBackup 开关
 * 2. 若开关关闭或 URI 为空 → return Result.success()（不做任何事）
 * 3. 调用 [BackupSerializer.snapshot] 拉取 Room 全表（一次）
 * 4. 通过 SAF 在 folder 下创建 ZIP 文件
 * 5. 调用 [BackupExporter.export] 写入 ZIP
 * 6. 写回 lastBackupAt 时间戳
 *
 * ## Phase 30 P7.1：文件名 / MIME 跟着加密走
 * - 明文：`.zip` + `application/zip`
 * - 加密：`.cyrbak` + `application/octet-stream`
 *
 * 扩展名不同是**故意的**：用户在文件管理器里一眼就能看出「这份是密文」，
 * 也不会误把密文文件当成普通 ZIP 打开。
 *
 * ## Phase 30 P7.1：失败要发通知
 * 以前失败只 `Result.retry()` —— 用户完全不知道自动备份已经坏了，
 * 只看到「上次备份」停在很久以前。现在失败会弹一条通知。
 */
@HiltWorker
class DailyAutoBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val serializer: BackupSerializer,
    private val exporter: BackupExporter,
    private val settings: SettingsRepository,
    private val passphraseStore: BackupPassphraseStore,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // ===== 1. 检查开关 =====
        val enabled = settings.autoBackupEnabled.first()
        if (!enabled) return Result.success()

        val folderUri = settings.backupFolderUri.first()
        if (folderUri.isBlank()) {
            // 没选目录就不备份
            return Result.success()
        }

        // ===== 2. 拉取快照（一次）=====
        val payload = when (val result = serializer.snapshot()) {
            is BackupResult.Success -> result.value
            is BackupResult.Failure -> {
                notifyFailure("自动备份失败", "读取数据失败：${result.message ?: result.error.name}")
                return Result.retry()
            }
        }

        // ===== 3. 决定这次备份怎么加密 =====
        // ⚠️ 拿不到密钥时**不能**退化成明文备份 —— 那等于用户以为加密了，
        //    实际躺在硬盘上的是明文。直接失败 + 通知。
        val encryption = passphraseStore.currentEncryption()
        if (encryption is BackupEncryption.Unavailable) {
            notifyFailure(
                "自动备份失败",
                "备份加密密钥不可用（口令模式未设置口令 / 设备密钥失效），已中止备份",
            )
            return Result.retry()
        }

        // ===== 4. 写 SAF =====
        val writeResult = writeToSaf(Uri.parse(folderUri), payload, encryption)
        return when (writeResult) {
            is BackupResult.Success -> {
                settings.setLastBackupAt(System.currentTimeMillis())
                Result.success()
            }
            is BackupResult.Failure -> {
                notifyFailure(
                    "自动备份失败",
                    writeResult.message ?: "写入备份目录失败：${writeResult.error.name}",
                )
                Result.retry()
            }
        }
    }

    private fun writeToSaf(
        folderUri: Uri,
        payload: BackupPayload,
        encryption: BackupEncryption,
    ): BackupResult<BackupExportOutcome> {
        return try {
            val resolver: ContentResolver = applicationContext.contentResolver
            val encrypted = encryption !is BackupEncryption.Plaintext
            // 文件名：明文 .zip / 加密 .cyrbak
            val baseName = BackupFormatVersion.defaultZipName()
                .removeSuffix(BackupFormatVersion.ZIP_SUFFIX)
            val fileName = baseName + if (encrypted) ENCRYPTED_EXTENSION else ZIP_EXTENSION
            val mimeType = if (encrypted) ENCRYPTED_MIME_TYPE else ZIP_MIME_TYPE

            val documentFile = DocumentFile.fromTreeUri(applicationContext, folderUri)
                ?: return BackupResult.Failure(BackupError.IO_ERROR, "无法解析 folderUri")

            val newDoc = documentFile.createFile(mimeType, fileName)
                ?: return BackupResult.Failure(BackupError.IO_ERROR, "无法在所选文件夹创建备份文件")
            val newFileUri = newDoc.uri

            val outputStream = resolver.openOutputStream(newFileUri)
                ?: return BackupResult.Failure(BackupError.IO_ERROR, "无法打开备份文件输出流")

            val result = try {
                outputStream.use { os -> exporter.export(payload, os, encryption) }
            } finally {
                // Phase 31：口令用完立刻擦掉，别在内存里留到 GC。
                // 导出器**不会**替我们擦（那是调用方的缓冲区，导出器无权改）。
                (encryption as? BackupEncryption.Passphrase)?.wipe()
            }
            // ⚠️ 导出成功但内容不完整时（超限被跳过的大附件）也要留痕 ——
            // 自动备份没人盯着 UI，日志是唯一的线索。
            if (result is BackupResult.Success && result.value.hasSkippedAttachments) {
                Log.w(
                    TAG,
                    "自动备份完成，但有 ${result.value.skippedAttachments.size} 个附件超过单文件上限未包含",
                )
            }
            if (result is BackupResult.Failure) {
                // 导出失败时把已经建出来的空文件删掉 —— 留个 0 字节的 .zip 在目录里
                // 会让用户以为「备份成功了但内容是空的」。
                runCatching { newDoc.delete() }
            }
            result
        } catch (t: Throwable) {
            BackupResult.Failure(
                BackupError.IO_ERROR,
                t.message ?: "SAF 写入失败：${t::class.java.simpleName}",
            )
        }
    }

    /**
     * 失败通知。
     *
     * Android 13+ 没给通知权限时 `notify` 会抛 [SecurityException] ——
     * 这里吞掉：备份失败本身已经通过 `Result.retry()` 反馈给 WorkManager 了，
     * 不该因为「弹不出通知」就把整个 Worker 搞挂。
     */
    private fun notifyFailure(title: String, message: String) {
        try {
            NotificationHelper.showNotification(
                context = applicationContext,
                channelId = NotificationHelper.CHANNEL_BACKUP,
                notificationId = NOTIFICATION_ID,
                title = title,
                content = message,
            )
            Log.w(TAG, "自动备份失败：$message")
        } catch (se: SecurityException) {
            Log.w(TAG, "通知权限被撤销，无法提示自动备份失败：${se.message}")
        }
    }

    companion object {
        private const val TAG = "DailyAutoBackupWorker"

        /** 明文备份的扩展名 */
        const val ZIP_EXTENSION: String = ".zip"

        /** 加密备份的扩展名（不是 .zip —— 让用户一眼看出是密文） */
        const val ENCRYPTED_EXTENSION: String = ".cyrbak"

        /** 明文备份的 MIME */
        const val ZIP_MIME_TYPE: String = "application/zip"

        /** 加密备份的 MIME（不是 ZIP，别骗文件管理器） */
        const val ENCRYPTED_MIME_TYPE: String = "application/octet-stream"

        /** 通知 ID（同一渠道下唯一） */
        private const val NOTIFICATION_ID = 8801
    }
}
