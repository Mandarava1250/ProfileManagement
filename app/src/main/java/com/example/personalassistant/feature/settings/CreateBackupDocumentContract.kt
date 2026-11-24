package com.example.personalassistant.feature.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract

/**
 * Phase 30 P7.1：创建备份文件时要用的 SAF 契约。
 *
 * @param mimeType 目标文件的 MIME（明文 `application/zip`，密文 `application/octet-stream`）
 * @param fileName 建议的文件名（**含扩展名**）
 */
data class BackupDocumentSpec(
    val mimeType: String,
    val fileName: String,
)

/**
 * 「新建文件」的 SAF 契约，但 mime type 跟文件名一起由**调用时**决定。
 *
 * ## 为什么不用 [androidx.activity.result.contract.ActivityResultContracts.CreateDocument]
 * 那个契约把 mime type 固定在**构造器**里，而 launcher 是 `remember` 住的 ——
 * 不能按「备份加密开关」重建它，于是「加密时用 .cyrbak / 明文时用 .zip，
 * mime type 也要跟着变」这件事塞不进去。
 *
 * 这里让输入（[BackupDocumentSpec]）同时带 mime type 与文件名，
 * 每次 launch 都能给出正确的组合。
 */
class CreateBackupDocumentContract : ActivityResultContract<BackupDocumentSpec, Uri?>() {

    override fun createIntent(context: Context, input: BackupDocumentSpec): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .putExtra(Intent.EXTRA_TITLE, input.fileName)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(input.mimeType))

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}
