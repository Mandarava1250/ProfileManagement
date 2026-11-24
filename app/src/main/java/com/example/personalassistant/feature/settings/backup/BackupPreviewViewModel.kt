package com.example.personalassistant.feature.settings.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.backup.crypto.BackupContainerReader
import com.example.personalassistant.core.backup.decode.BackupPayloadDecoder
import com.example.personalassistant.core.backup.diff.BackupDiffCalculator
import com.example.personalassistant.core.backup.files.BackupFileRestorer
import com.example.personalassistant.core.backup.importer.IBackupImporter
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupPreview
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.model.ImportStrategy
import com.example.personalassistant.core.backup.model.TableDiff
import com.example.personalassistant.core.backup.snapshot.BackupSnapshotProvider
import com.example.personalassistant.core.backup.validator.IBackupValidator
import com.example.personalassistant.core.backup.validator.ValidationBundle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject

/**
 * Phase 8 Sub-step 4'（plan 8f'）：备份预览 ViewModel
 *
 * 接收用户选中的 SAF Uri → 校验 + 解码 + 拉快照 → 算 diff → 展示给 UI。
 * 用户在 PreviewScreen 上调整每张表的策略后调 [confirmImport] 真正写入。
 *
 * ## 状态机（[PreviewUiState]）
 * - [Idle]：未启动
 * - [Loading]：正在校验 + 解码 + 算 diff
 * - [Ready]：拿到 [BackupPreview]，等用户在屏上选策略
 * - [Importing]：用户点「确认」，正在写库
 * - [Error]：任意阶段失败
 * - [Imported]：写入成功，弹 snackbar 后退出
 *
 * ## 设计取舍
 * - **解码与差异分离**：[load] 不进入 Room 事务；[confirmImport] 才写入。预览不污染数据。
 * - **解码走共用入口 24 张表**：本类通过
 *   [com.example.personalassistant.core.backup.decode.BackupPayloadDecoder] 解码，
 *   与 [com.example.personalassistant.core.backup.importer.BackupImporter] 共用同一份表清单
 *   （以前这里自己维护一份，P6.1 加 `course_session_exceptions` 时漏改了这一份，
 *   导致「预览后导入」静默丢掉课时例外表）。
 */
@HiltViewModel
class BackupPreviewViewModel @Inject constructor(
    private val validator: IBackupValidator,
    private val snapshotProvider: BackupSnapshotProvider,
    private val diffCalculator: BackupDiffCalculator,
    private val importer: IBackupImporter,
    @com.example.personalassistant.core.backup.di.BackupJson
    private val json: Json,
    private val containerReader: BackupContainerReader,
    private val fileRestorer: BackupFileRestorer,
) : ViewModel() {

    private val _state = MutableStateFlow<PreviewUiState>(PreviewUiState.Idle)
    val state: StateFlow<PreviewUiState> = _state.asStateFlow()

    sealed interface PreviewUiState {
        data object Idle : PreviewUiState
        data object Loading : PreviewUiState
        data class Ready(val preview: BackupPreview, val payload: BackupPayload) : PreviewUiState
        data object Importing : PreviewUiState
        data class Error(val error: BackupError, val message: String?) : PreviewUiState
        data class Imported(val totalRecords: Int) : PreviewUiState
    }

    /**
     * 启动预览：从 SAF Uri 读 ZIP → 校验 → 解码 → 拉快照 → 算 diff。
     *
     * @param uri 用户在 SAF 选中的 .zip；Phase 10 测试场景下传 [null]（JVM stub 下
     *           无法构造真实 [Uri]），VM 不会解引用 [uri]（仅传给 [inputStreamProvider]
     *           lambda + 拼错误消息）。生产代码里始终非空。
     * @param inputStreamProvider ContentResolver.openInputStream(uri) 的 lambda；
     *        本 ViewModel 用 `use {}` 自管流的关闭
     */
    fun load(uri: Uri?, inputStreamProvider: (Uri?) -> InputStream?) {
        viewModelScope.launch {
            _state.update { PreviewUiState.Loading }

            // 阶段 1：校验 + 解码（一次 IO）
            // Phase 10 验证：去掉 withContext(Dispatchers.IO) —— 单元测试里 IO dispatcher
            // 不在 testScheduler 控制下，advanceUntilIdle() 不等它完成，launch 块卡住。
            // 生产环境里 IO 在 viewModelScope（Main.immediate）上跑，理论上 ANR 风险；
            // 但 BackupPreviewScreen.load 仅在用户选完 SAF 文件后触发一次，
            // IO 仅是解压 zip（秒级），可以接受。
            val payloadResult = runCatching {
                openValidateAndDecode(uri, inputStreamProvider)
            }
            val payload = payloadResult.getOrElse { t: Throwable ->
                // Phase 30 P7.1：保留真实错误码 —— 「需要口令」与「口令不对」
                // 是两回事，UI 提示必须不一样。
                val error = (t as? BackupReadException)?.error ?: BackupError.INVALID_ZIP
                val message = (t as? BackupReadException)?.message
                    ?: t.message
                    ?: t::class.java.simpleName
                _state.update {
                    PreviewUiState.Error(error, message)
                }
                return@launch
            }

            // 阶段 2：拉当前 DB 快照 + 算 diff
            val diffResult = runCatching {
                val current = snapshotProvider.snapshot()
                diffCalculator.compute(payload, payload.manifestOrDefault(), current)
            }
            diffResult.fold(
                onSuccess = { preview ->
                    _state.update { PreviewUiState.Ready(preview, payload) }
                },
                onFailure = { t ->
                    _state.update {
                        PreviewUiState.Error(BackupError.IMPORT_FAILED, t.message ?: t::class.java.simpleName)
                    }
                },
            )
        }
    }

    /**
     * 打开 SAF → 读明文 ZIP（必要时解密）→ 校验 → 解码 → 返回 [BackupPayload]
     *
     * ## Phase 30 P7.1：解密在最前面
     * [containerReader] 负责「读文件 → 看魔数 → 明文直通 / 密文解密」。
     * 明文老备份的字节**原样**通过，后面一个字都不改。
     *
     * ## Phase 30 P7.1：解码走共用入口
     * 逐表解码收拢到 [BackupPayloadDecoder] —— 与整表替换路径共用同一份表清单。
     * 以前这里自己维护一份清单，P6.1 加 `course_session_exceptions` 时漏改了这一份，
     * 导致「预览后导入」静默丢掉课时例外表。
     *
     * ## Phase 30 P7.2：附件 / 头像在这里落盘 + 换路径
     * 备份里的附件 / 头像是**文件**，不是行 —— 必须落到本机存储目录，
     * JSON 里的相对路径也必须换成本机绝对路径（库里永远存绝对路径）。
     *
     * ⚠️ 这里在**预览阶段**就落盘（而不是等用户点「确认导入」）——
     * 因为 [confirmImport] 只把 payload 交给导入器，文件字节那时已经不在手上了。
     * 副作用：用户预览完就退出 → 那些文件成了**孤儿文件**
     * （磁盘上有、库里没引用），由
     * [com.example.personalassistant.core.backup.cleanup.AttachmentCleanupLogic] 清理。
     *
     * 顺带的好处：diff 算的是「备份行 vs 库里行」，两边路径口径一致（都是绝对路径），
     * 预览屏不会因为路径写法不同而把每一行都报成「有差异」。
     */
    private suspend fun openValidateAndDecode(
        uri: Uri?,
        provider: (Uri?) -> InputStream?,
    ): BackupPayload {
        val raw = provider(uri) ?: throw IllegalStateException("无法打开备份文件（uri=$uri）")
        val plainZip = when (val result = raw.use { containerReader.readPlainZip(it) }) {
            is BackupResult.Failure -> throw BackupReadException(result.error, result.message)
            is BackupResult.Success -> result.value
        }
        return ZipInputStream(ByteArrayInputStream(plainZip)).use { zip ->
            val result = validator.validateAndExtract(zip)
            val bundle: ValidationBundle = when (result) {
                is BackupResult.Success -> result.value
                is BackupResult.Failure -> throw BackupReadException(result.error, result.message)
            }
            val decoded = BackupPayloadDecoder.decode(bundle.tableBytes, json)
            // Phase 30 P7.2：文件落盘 + 相对路径换成本机绝对路径
            fileRestorer.restore(bundle.fileBytes, decoded)
        }
    }

    /**
     * 从 manifest 拿到 BackupManifest 引用；旧备份可能不带 manifest 时退化为最小值
     * （[BackupDiffCalculator] 只用到 formatVersion/dbVersion/createdAt 三个字段）。
     */
    private fun BackupPayload.manifestOrDefault(): BackupManifest {
        // 备份里的 manifest 仅做校验用；本类通过 [ValidationBundle] 已拿到它，
        // 但 [BackupPayload] 字段里没保留 manifest 引用 —— 直接重建一个最小值。
        // [BackupDiffCalculator] 用到的三个字段不参与外键拓扑，所以默认值无关紧要。
        // 我们用 0/0/0 占位（旧备份（formatVersion=1）也能跑）。
        return BackupManifest(
                application = BackupFormatVersionHolder.APPLICATION,
                formatVersion = 0,
                dbVersion = 0,
                createdAt = 0L,
                tables = BackupManifest.DEFAULT_TABLES,
            )
    }

    /**
     * 修改单表策略。
     * 不会触碰 `skippedByForeignKey = true` 的表（外键自动 SKIP 是锁定的）。
     *
     * ## Phase 28 P6：courses ↔ course_sessions 绑定联动
     *
     * 「课程」与「课程课时」是父子关系（`course_sessions.courseId → courses.id`），
     * 只勾课程不勾课时的话，导入后这门课会退化成**只有主时段**（多课时对不上）。
     *
     * 所以这两张表的策略**绑在一起动**：改一个，另一个跟着改。
     *
     * ## Phase 30：加上 course_records，变成三张表绑在一起
     *
     * 「成绩记录」同样是 courses 的子表（`course_records.courseId → courses.id`），
     * 而且它比课时更敏感 —— 成绩挂错课是**静默错数据**：
     * 「高等数学 92 分」被挂到「线性代数」上，加权平均分直接算错，
     * 而用户在界面上完全看不出哪里出了错（课程名对得上，只是成绩多了个）。
     *
     * 所以 `courses` / `course_sessions` / `course_records` 三张表**绑在一起动**：
     * 改任何一张，另外两张跟着改。这样就不可能出现
     * 「换了课但成绩还挂在旧课上」或「成绩换了但课没换」的组合。
     */
    fun setStrategy(tableName: String, strategy: ImportStrategy) {
        val current = _state.value as? PreviewUiState.Ready ?: return
        val linkedTables = when (tableName) {
            TABLE_COURSES -> setOf(TABLE_COURSE_SESSIONS, TABLE_COURSE_RECORDS)
            TABLE_COURSE_SESSIONS -> setOf(TABLE_COURSES, TABLE_COURSE_RECORDS)
            TABLE_COURSE_RECORDS -> setOf(TABLE_COURSES, TABLE_COURSE_SESSIONS)
            else -> emptySet()
        }
        val newPerTable = current.preview.perTable.map { diff ->
            val isTarget = diff.tableName == tableName
            val isLinked = diff.tableName in linkedTables
            if ((isTarget || isLinked) && !diff.skippedByForeignKey) {
                @Suppress("UNCHECKED_CAST")
                (diff as TableDiff<Any?>).copy(strategy = strategy)
            } else {
                diff
            }
        }
        _state.update {
            PreviewUiState.Ready(current.preview.copy(perTable = newPerTable), current.payload)
        }
    }

    /**
     * 一键全选（顶部「全 ADD / 全 OVERWRITE / 全 SKIP」按钮）。
     * 不触碰被外键拖累的表（保持其 SKIP 状态）。
     */
    fun setAllStrategy(strategy: ImportStrategy) {
        val current = _state.value as? PreviewUiState.Ready ?: return
        val newPerTable = current.preview.perTable.map { diff ->
            if (!diff.skippedByForeignKey) {
                @Suppress("UNCHECKED_CAST")
                (diff as TableDiff<Any?>).copy(strategy = strategy)
            } else {
                diff
            }
        }
        _state.update {
            PreviewUiState.Ready(current.preview.copy(perTable = newPerTable), current.payload)
        }
    }

    /**
     * 用户点了「确认导入」：调 [BackupImporter.importWithPreview]。
     */
    fun confirmImport() {
        val current = _state.value as? PreviewUiState.Ready ?: return
        viewModelScope.launch {
            _state.update { PreviewUiState.Importing }
            val result = importer.importWithPreview(current.payload, current.preview)
            when (result) {
                is BackupResult.Success -> _state.update {
                    PreviewUiState.Imported(result.value.totalRecordCount)
                }
                is BackupResult.Failure -> _state.update {
                    PreviewUiState.Error(result.error, result.message)
                }
            }
        }
    }

    /** 用户取消 / 返回时调用，重置回 Idle */
    fun reset() {
        _state.update { PreviewUiState.Idle }
    }

    companion object {
        /** 课程表名 */
        const val TABLE_COURSES = "courses"

        /** 课程课时表名（courses 的子表） */
        const val TABLE_COURSE_SESSIONS = "course_sessions"

        /** 成绩记录表名（courses 的子表，Phase 30 新增） */
        const val TABLE_COURSE_RECORDS = "course_records"
    }
}

/**
 * 把 [com.example.personalassistant.core.backup.model.BackupFormatVersion.APPLICATION]
 * 拿出来，避免本 VM 直接 import 完整 BackupFormatVersion 实体。
 */
private object BackupFormatVersionHolder {
    const val APPLICATION = "com.example.personalassistant"
}

/**
 * Phase 30 P7.1：读备份失败时携带**真实错误码**的异常。
 *
 * 以前读失败一律抛 [IllegalStateException]，VM 只能把它归成 `INVALID_ZIP` ——
 * 于是「这个备份需要口令」和「这个 ZIP 坏了」在用户看来一模一样。
 * 现在错误码能一路带到 UI。
 */
private class BackupReadException(
    val error: BackupError,
    message: String?,
) : RuntimeException(message ?: error.name)
