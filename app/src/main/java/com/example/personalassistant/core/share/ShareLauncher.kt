package com.example.personalassistant.core.share

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Phase 30 P8：分享出口（Intent 封装 + 剪贴板）
 *
 * ## 分层
 *
 * 本文件是**纯 Android 层**：不 import 任何 `feature.*` 的领域模型。
 * 领域模型 → 文本的转换放在各自的 feature 里（课表见
 * [com.example.personalassistant.feature.timetable.domain.usecase.ExportTimetableTextUseCase]），
 * 本文件只负责「把一段文本 / 一个文件递到系统分享面板」。
 *
 * ## 为什么统一走 `Intent.createChooser`
 *
 * 直接 `startActivity(ACTION_SEND)` 在部分机型上会静默失败或被系统拦截；
 * `createChooser` 明确弹出「分享到…」面板，用户能看见，也能换目标。
 */
object ShareLauncher {

    /** 纯文本的 MIME */
    const val MIME_TEXT = "text/plain"

    /** CSV 的 MIME */
    const val MIME_CSV = "text/csv"

    /**
     * 分享一段纯文本
     *
     * @param context 发起分享的 Context（Compose 里用 `LocalContext.current`）
     * @param text 要分享的正文
     * @param subject 标题（部分应用会拿它当标题，能省一次输入）
     * @param chooserTitle 分享面板的标题
     */
    fun shareText(context: Context, text: String, subject: String, chooserTitle: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TEXT
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        context.startChooser(Intent.createChooser(sendIntent, chooserTitle))
    }

    /**
     * 分享一个文件
     *
     * ## 为什么必须走 FileProvider
     *
     * Android 7.0 起，传 `file://` URI 给别的应用会直接抛 `FileUriExposedException`
     * —— 别的应用没有权限读你 App 私有目录里的文件。
     * 正确做法是用 [FileProvider] 换成一个 `content://` URI，
     * 再用 `FLAG_GRANT_READ_URI_PERMISSION` 把读权限临时授给接收方。
     *
     * @param context 发起分享的 Context
     * @param file 要分享的文件（必须落在 `res/xml/file_paths.xml` 声明的路径下）
     * @param mimeType 文件的 MIME（CSV 用 [MIME_CSV]）
     * @param chooserTitle 分享面板的标题
     */
    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            // 接收方要临时读权限才能打开这个文件
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startChooser(Intent.createChooser(sendIntent, chooserTitle))
    }

    /**
     * 复制到剪贴板
     *
     * 「分享」不一定非得有接收方 —— 想把课表贴进聊天框，
     * 「复制」比「分享」少一步。系统剪贴板在 Android 13+ 会自带提示，
     * 这里不用再弹 Snackbar。
     *
     * @param context Context
     * @param label 剪贴板条目的标签（长按剪贴板时显示的名字）
     * @param text 要复制的正文
     */
    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /**
     * FileProvider 的 authority
     *
     * ⚠️ 必须跟 `AndroidManifest.xml` 里声明的 `${applicationId}.fileprovider` 一致。
     * 用 [Context.getPackageName] 而不是硬编码 —— debug 包名带 `.debug` 后缀，
     * 写死会在 debug 包上直接抛 `IllegalArgumentException`。
     */
    fun fileProviderAuthority(context: Context): String = "${context.packageName}.fileprovider"

    /**
     * 启动 Intent
     *
     * Context 不是 Activity 时（比如从 Service 里调）必须加 `FLAG_ACTIVITY_NEW_TASK`，
     * 否则会抛 `AndroidRuntimeException: Calling startActivity() from outside of an Activity context`。
     * 是 Activity 就不加 —— 加了会多出一个任务栈，用户体验不对。
     */
    private fun Context.startChooser(chooser: Intent) {
        if (this !is Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(chooser)
    }
}
