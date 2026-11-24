package com.example.personalassistant.core.share

import android.content.Context
import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.core.utils.DateUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 30 P8：CSV 字符串 → 落盘文件（分享用）
 *
 * ## 落在哪：`cacheDir/share/`
 *
 * 选 `cacheDir` 而不选 `filesDir`，理由跟
 * [com.example.personalassistant.core.storage.AttachmentStore] 正好相反：
 *
 * - 附件是**用户数据**（用户拍的照片），不能被系统清掉 → `filesDir`
 * - 分享件是**临时产物**（一份账本 CSV 的副本），发完就没用了 →
 *   放 `cacheDir`，系统随时可以回收，不占用户空间
 *
 * `cacheDir` 里的路径必须同步声明在 `res/xml/file_paths.xml` 的
 * `<cache-path>` 里，否则 `FileProvider.getUriForFile` 会抛
 * `IllegalArgumentException: Failed to find configured root`。
 *
 * ## BOM：为什么写文件时才加
 *
 * CSV **字符串**不带 BOM，但**文件**带。
 *
 * - 字符串不带 BOM：导入端 [com.example.personalassistant.feature.finance.domain.usecase.ImportTransactionsUseCase]
 *   解析的是我们自己导出的字符串，两边口径一致最重要。
 * - 文件带 BOM：Excel 双击打开 UTF-8 CSV 时，默认按本地编码猜，
 *   中文会变成乱码。开头放一个 `\uFEFF`（UTF-8 BOM），
 *   Excel 就会认出「这是 UTF-8」。
 *
 * 两种口径**故意**分开：字符串口径归导入导出链路管，文件口径归分享链路管，
 * 互不污染 —— 改文件那层不会波及导入解析。
 */
@Singleton
class CsvFileWriter @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) {

    /**
     * 把 CSV 字符串写成分享用的文件
     *
     * @param csv CSV 字符串（**不含** BOM，本函数负责补）
     * @param baseName 文件名主体（不含日期与扩展名），如「账本」
     * @return 写好的文件（`cacheDir/share/{baseName}_{yyyy-MM-dd}.csv`）
     */
    suspend fun write(csv: String, baseName: String): File = withContext(dispatcher) {
        writeCsvFile(
            dir = File(context.cacheDir, SHARE_SUBDIR),
            csv = csv,
            baseName = baseName,
            dateStamp = DateUtils.formatDate(System.currentTimeMillis()),
        )
    }

    companion object {
        /** 分享件在 `cacheDir` 下的子目录名（必须与 `file_paths.xml` 对上） */
        const val SHARE_SUBDIR = "share"

        /** UTF-8 BOM —— 让 Excel 认出编码 */
        const val UTF8_BOM = "\uFEFF"
    }
}

/**
 * 把 CSV 字符串写成文件（**顶层函数** —— JVM 单测直接调它，不需要 Context）
 *
 * 抽成顶层函数是为了能测：
 * JVM 单测里 `Context` 是不可用的（`isReturnDefaultValues` 只让方法返回默认值，
 * `cacheDir` 会是 null），而文件写入本身跟 Context 无关。
 *
 * @param dir 目标目录（不存在会自动创建）
 * @param csv CSV 字符串（**不含** BOM）
 * @param baseName 文件名主体
 * @param dateStamp 日期戳（`yyyy-MM-dd`）
 * @return 写好的文件
 */
fun writeCsvFile(dir: File, csv: String, baseName: String, dateStamp: String): File {
    if (!dir.exists()) {
        dir.mkdirs()
    }
    val file = File(dir, "${baseName}_$dateStamp.csv")
    // BOM + 内容，一次性写出
    file.writeText(CsvFileWriter.UTF8_BOM + csv, Charsets.UTF_8)
    return file
}
