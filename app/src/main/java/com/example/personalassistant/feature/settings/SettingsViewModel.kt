package com.example.personalassistant.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.personalassistant.core.backup.crypto.BackupEncryption
import com.example.personalassistant.core.backup.crypto.BackupEncryptionMode
import com.example.personalassistant.core.backup.crypto.BackupPassphraseStore
import com.example.personalassistant.core.backup.di.BackupWorkerScheduler
import com.example.personalassistant.core.backup.exporter.BackupExporter
import com.example.personalassistant.core.backup.model.BackupLimits
import com.example.personalassistant.core.backup.importer.BackupImporter
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.serializer.BackupSerializer
import com.example.personalassistant.core.holiday.data.HolidayRepository
import com.example.personalassistant.core.holiday.di.HolidayReminderScheduler
import com.example.personalassistant.core.reset.ResetEvent
import com.example.personalassistant.core.reset.ResetReport
import com.example.personalassistant.core.reset.ResetRepository
import com.example.personalassistant.feature.finance.domain.repository.CategoryBudgetSettings
import com.example.personalassistant.feature.profile.data.AccountRepository
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.profile.data.SetAccountAvatarUseCase
import com.example.personalassistant.feature.profile.data.local.AccountIds
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.profile.presentation.PendingAccountDeletion
import com.example.personalassistant.feature.settings.theme.ObserveThemePreferencesUseCase
import com.example.personalassistant.feature.settings.theme.SetDynamicColorUseCase
import com.example.personalassistant.feature.settings.theme.SetThemeModeUseCase
import com.example.personalassistant.feature.settings.theme.ThemeMode
import com.example.personalassistant.feature.settings.theme.ThemePreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

/**
 * Phase 8 Sub-step 4+6+8：备份 / 主题 / 节假日 设置 ViewModel
 *
 * 暴露：
 * - [themePreferences]：主题偏好（mode + dynamicColor，来自 ThemeRepository）
 * - [accounts] / [currentAccountId]：Phase 3 记账账户列表与当前账户
 * - [pendingDeletion]：待二次确认的删除请求（null = 不弹框）
 * - [backupState]：备份偏好（autoBackup / folderUri / lastBackupAt）
 * - [holidayState]：节假日/智能提醒偏好（avoid / eveningEnabled / time / 数据范围 / 同步提示）
 * - [statusMessage]：操作反馈（成功/失败消息）
 * - [exportNow]：立即备份（用户给 OutputStream，由 ViewModel 写入 payload）
 * - [importNow]：立即导入（用户给 InputStream）
 * - [setAutoBackup]：切换自动备份（同时启用/禁用 Worker）
 * - [setBackupFolderUri]：更新目录 URI
 * - [setThemeMode] / [setDynamicColor]：主题偏好写操作
 * - [setHolidayAvoidEnabled] / [setHolidayEveningEnabled] / [setHolidayEveningTime]：节假日偏好
 * - [triggerHolidaySync]：占位同步入口（当前 Stub）
 * - [switchAccount] / [createAccount] / [renameAccount] /
 *   [requestDeleteAccount] / [confirmDeleteAccount] / [dismissDeleteAccount]：账户管理
 * - [onAvatarPicked] / [onAvatarRemoved]：Phase 4 账户头像
 * - [dismissHolidaySyncPrompt]：用户关闭「节假日数据即将过期」弹窗
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val serializer: BackupSerializer,
    private val exporter: BackupExporter,
    private val importer: BackupImporter,
    private val backupWorkerScheduler: BackupWorkerScheduler,
    private val holidayReminderScheduler: HolidayReminderScheduler,
    private val holidayRepository: HolidayRepository,
    observeThemePreferences: ObserveThemePreferencesUseCase,
    private val setThemeModeUseCase: SetThemeModeUseCase,
    private val setDynamicColorUseCase: SetDynamicColorUseCase,
    private val accountRepository: AccountRepository,
    private val currentAccountRepository: CurrentAccountRepository,
    private val setAccountAvatar: SetAccountAvatarUseCase,
    private val resetRepository: ResetRepository,
    private val categoryBudgetSettings: CategoryBudgetSettings,
    // Phase 30 P7.1：备份加密的口令 / 密钥存取
    private val passphraseStore: BackupPassphraseStore,
) : ViewModel() {

    /** 主题偏好快照（mode + dynamicColor） */
    val themePreferences: StateFlow<ThemePreferences> = observeThemePreferences()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ThemePreferences(),
        )

    /** 备份偏好快照 */
    val backupState: StateFlow<BackupPreferencesUi> = combineBackupFlows()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = BackupPreferencesUi(),
        )

    /** Phase 8 Sub-step 8：节假日/智能提醒偏好快照 */
    val holidayState: StateFlow<HolidayPreferencesUi> = combineHolidayFlows()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = HolidayPreferencesUi(),
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // ===== Phase 30 P5：分类预算总开关 =====

    /**
     * 分类预算总开关（**默认关**）
     *
     * 设置页是**权威入口** —— 预算弹窗里那个只是「就近」的快捷开关。
     * 两边共享同一个 DataStore 键（`finance_category_budget_enabled`），
     * 所以改哪边，另一边立刻同步。
     *
     * 关闭**不删数据**：只是不再显示分类预算区、也不再参与计算；
     * 用户重新打开时，之前设过的额度还在。
     *
     * ⚠️ 依赖方向说明：本模块读 `feature.finance.domain.repository` 的偏好接口，
     * 与既有的 `feature.settings.sections.FinanceSection` → `feature.finance.domain.BillingCycle`
     * 是同一条依赖线（设置页渲染记账域的模型与偏好），不是新引入的方向。
     */
    val categoryBudgetEnabled: StateFlow<Boolean> = categoryBudgetSettings.categoryBudgetEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )

    fun setCategoryBudgetEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runCatching { categoryBudgetSettings.setCategoryBudgetEnabled(enabled) }
                .onFailure { e -> _statusMessage.value = "设置失败：${e.message}" }
        }
    }

    // ===== Phase 3：记账账户 =====

    /** 全部账户（Room Flow，新建/删除后自动重发） */
    val accounts: StateFlow<List<UserProfileEntity>> = accountRepository.observeAccounts()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    /** 当前账户 id（DataStore Flow） */
    val currentAccountId: StateFlow<Long> = currentAccountRepository.currentAccountIdFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AccountIds.DEFAULT_ACCOUNT_ID,
        )

    /** 待二次确认的删除请求（null = 不弹删除确认框） */
    private val _pendingDeletion = MutableStateFlow<PendingAccountDeletion?>(null)
    val pendingDeletion: StateFlow<PendingAccountDeletion?> = _pendingDeletion.asStateFlow()

    fun switchAccount(accountId: Long) {
        viewModelScope.launch {
            currentAccountRepository.setCurrentAccountId(accountId)
            // 不刷记账页：FinanceRepositoryImpl 的 flatMapLatest 会自动重发读流
        }
    }

    fun createAccount(name: String) {
        viewModelScope.launch {
            runCatching { accountRepository.createAccount(name) }
                .onSuccess {
                    _statusMessage.value = "已创建账户「${name.trim()}」"
                }
                .onFailure { e ->
                    _statusMessage.value = "创建失败：${e.message ?: "账户名不合法"}"
                }
        }
    }

    fun renameAccount(accountId: Long, name: String) {
        viewModelScope.launch {
            runCatching { accountRepository.renameAccount(accountId, name) }
                .onSuccess { _statusMessage.value = "已重命名" }
                .onFailure { e -> _statusMessage.value = "重命名失败：${e.message}" }
        }
    }

    /**
     * Phase 5：设置账户期初余额。
     *
     * 这是余额链路唯一的「直接改余额」入口（其余都是记账派生），所以反馈要明说改的是期初：
     * 用户看到新余额与输入值不同时，得知道差在流水上，而不是「输错了」。
     */
    fun setInitialBalance(accountId: Long, balance: Double) {
        viewModelScope.launch {
            runCatching { accountRepository.setInitialBalance(accountId, balance) }
                .onSuccess { _statusMessage.value = "期初余额已设为 $balance（当前余额会随之重算）" }
                .onFailure { e -> _statusMessage.value = "设置失败：${e.message ?: "请输入有效金额"}" }
        }
    }

    /**
     * 用户点了删除按钮：先查该账户流水数，回填给二次确认文案。
     *
     * 不在此处直接删 —— 删账户不可恢复，必须让 UI 再确认一次。
     */
    fun requestDeleteAccount(account: UserProfileEntity) {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                accountRepository.transactionCount(account.id)
            }
            _pendingDeletion.value = PendingAccountDeletion(
                accountId = account.id,
                name = account.name,
                transactionCount = count,
            )
        }
    }

    fun confirmDeleteAccount() {
        val pending = _pendingDeletion.value ?: return
        viewModelScope.launch {
            runCatching { accountRepository.deleteAccount(pending.accountId) }
                .onSuccess {
                    _pendingDeletion.value = null
                    _statusMessage.value = "已删除账户「${pending.name}」及其记账数据"
                }
                .onFailure { e ->
                    _pendingDeletion.value = null
                    _statusMessage.value = "删除失败：${e.message ?: "至少需要保留一个账户"}"
                }
        }
    }

    fun dismissDeleteAccount() {
        _pendingDeletion.value = null
    }

    // ===== Phase 4：账户头像 =====

    /**
     * 用户从 PhotoPicker 选完图。
     *
     * 真正的「先存新 → 再写库 → 后删旧」顺序守卫在 [SetAccountAvatarUseCase] 里，
     * 本方只负责把失败翻译成可理解的提示（不删旧像是关键不变量，不能在这里自己拼）。
     */
    fun onAvatarPicked(accountId: Long, source: android.net.Uri) {
        viewModelScope.launch {
            val ok = runCatching { setAccountAvatar(accountId, source) }
                .getOrElse { e ->
                    _statusMessage.value = "头像设置失败：${e.message ?: "账户不存在"}"
                    return@launch
                }
            _statusMessage.value = if (ok) "头像已更新" else "无法读取所选图片，已保留原头像"
        }
    }

    /** 移除头像（连带删文件） */
    fun onAvatarRemoved(accountId: Long) {
        viewModelScope.launch {
            val ok = runCatching { setAccountAvatar.clear(accountId) }.getOrDefault(false)
            _statusMessage.value = if (ok) "已移除头像" else "移除失败：账户不存在"
        }
    }

    /** Phase 8 Sub-step 8：网络授权同步提示（null = 不显示） */
    private val _syncPromptYear = MutableStateFlow<Int?>(null)
    val syncPromptYear: StateFlow<Int?> = _syncPromptYear.asStateFlow()

    init {
        // 启动时检测节假日数据是否需要联网同步（每年触发一次）
        viewModelScope.launch {
            val maxYear = withContext(Dispatchers.IO) { holidayRepository.getMaxYear() }
            val currentYear = LocalDate.now().year
            if (maxYear != null && currentYear > maxYear) {
                _syncPromptYear.value = currentYear
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { setThemeModeUseCase(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { setDynamicColorUseCase(enabled) }
    }

    fun setAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoBackupEnabled(enabled)
            if (enabled) {
                backupWorkerScheduler.scheduleDaily()
            } else {
                backupWorkerScheduler.cancelDaily()
            }
        }
    }

    fun setBackupFolderUri(uri: String) {
        viewModelScope.launch { repository.setBackupFolderUri(uri) }
    }

    // ===== Phase 8 Sub-step 8：节假日/智能提醒 =====

    fun setHolidayAvoidEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setHolidayAvoidEnabled(enabled) }
    }

    /**
     * 切换每日提前通知开关。
     *
     * - true  → 立即按当前 hour/minute 重新调度（[HolidayReminderScheduler] 内部 UPDATE）
     * - false → 取消 Worker,不再有提前通知
     */
    fun setHolidayEveningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setHolidayEveningReminderEnabled(enabled)
            val current = holidayState.value
            if (enabled) {
                holidayReminderScheduler.scheduleEveningReminder(
                    hour = current.eveningHour,
                    minute = current.eveningMinute,
                )
            } else {
                holidayReminderScheduler.cancelEveningReminder()
            }
        }
    }

    /**
     * 调整提前通知时间。开关没变也会重新调度,保证时间生效。
     */
    fun setHolidayEveningTime(hour: Int, minute: Int) {
        require(hour in 0..23) { "hour must be 0..23" }
        require(minute in 0..59) { "minute must be 0..59" }
        viewModelScope.launch {
            repository.setHolidayEveningTime(hour, minute)
            if (holidayState.value.eveningEnabled) {
                holidayReminderScheduler.scheduleEveningReminder(hour, minute)
            }
        }
    }

    /**
     * 触发节假日数据同步。
     *
     * ## Phase 31：不再谎报成功
     *
     * 修复前的实现（`StubHolidaySyncGateway` 恒返回 `true`）会让这里
     * 显示「节假日数据已同步（$year）」——但**一个字节都没同步**。
     * 用户看到成功提示却发现新一年的假期数据没出现，只能怀疑 App 坏了。
     *
     * 现在 [StubHolidaySyncGateway] 如实返回 `false`。
     * 这里据此显示「网络同步暂未启用（当前仅含预置数据）」——
     * 这是一个**准确**的描述：预置数据是真的有，只是没有联网拉取新数据。
     *
     * 未来接上真网络实现后，`sync` 返回 `true` 会自动走「已同步」分支，
     * 文案不需要再改。
     */
    fun triggerHolidaySync() {
        val year = _syncPromptYear.value ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { holidayRepository.syncHolidaysForYear(year) }
            _statusMessage.value = if (ok) {
                "节假日数据已同步（$year）"
            } else {
                // 如实告知：不是「失败」，而是「这个能力还没接上」。
                // 用户能据此判断：预置数据仍可用，不必反复点。
                "网络同步暂未启用，当前仅有预置数据"
            }
            _syncPromptYear.value = null
        }
    }

    /** 用户关闭「节假日数据即将过期」弹窗 */
    fun dismissHolidaySyncPrompt() {
        _syncPromptYear.value = null
    }

    // ===== Phase 6：清除全部数据 =====

    /**
     * 重置流程状态机（设置页长按按钮驱动）。
     *
     * 状态转移：
     * - Idle → 用户点「清除数据」 → SuggestBackup（先弹"建议先备份"）
     * - SuggestBackup → 用户选「先备份」→ 调 onBackupBeforeReset → 返回 Idle
     * - SuggestBackup → 用户选「直接清」→ LongPress（弹长按 3 秒对话框）
     * - LongPress → 长按 3 秒成功 → Running → Done
     * - LongPress → 用户取消 → Idle
     * - Done → 用户看完 → Idle
     */
    sealed interface ResetUiState {
        data object Idle : ResetUiState
        data object SuggestBackup : ResetUiState
        data object LongPress : ResetUiState
        data object Running : ResetUiState
        data class Done(val report: ResetReport) : ResetUiState
    }

    private val _resetState = kotlinx.coroutines.flow.MutableStateFlow<ResetUiState>(ResetUiState.Idle)
    val resetState: kotlinx.coroutines.flow.StateFlow<ResetUiState> = _resetState.asStateFlow()

    init {
        // 监听 ResetRepository 完成的 report（兜底；UI 主要走 resetState 的 Done）
        viewModelScope.launch {
            resetRepository.resetEvents.collect { event ->
                when (event) {
                    is ResetEvent.Completed -> {
                        // 如果 UI 没显示 Done（极端 race），强制同步
                        if (_resetState.value !is ResetUiState.Done) {
                            _resetState.value = ResetUiState.Done(event.report)
                        }
                        emitResetStatus(event.report)
                    }
                }
            }
        }
    }

    /** 用户点「清除数据」按钮：进入 SuggestBackup 状态 */
    fun requestReset() {
        if (_resetState.value is ResetUiState.Running) return  // 防止重入
        _resetState.value = ResetUiState.SuggestBackup
    }

    /** 「先备份再清」：调 ViewModel 暴露的 exportNow，回退到 Idle */
    fun backupThenReset(outputStream: java.io.OutputStream, onComplete: (Boolean) -> Unit) {
        exportNow(outputStream) { ok ->
            _resetState.value = ResetUiState.Idle
            onComplete(ok)
        }
    }

    /** 「直接清」：进入长按 3 秒状态 */
    fun skipBackupAndReset() {
        _resetState.value = ResetUiState.LongPress
    }

    /** 长按 3 秒完成（由 UI 计时器回调），进入 Running 并真正清 */
    fun confirmResetAfterLongPress() {
        if (_resetState.value !is ResetUiState.LongPress) return
        _resetState.value = ResetUiState.Running
        viewModelScope.launch {
            val report = runCatching { resetRepository.resetAll() }
                .getOrElse { ResetReport(false, false, false, false) }
            _resetState.value = ResetUiState.Done(report)
            emitResetStatus(report)
        }
    }

    /** 用户在任何中间态点取消，回到 Idle */
    fun cancelReset() {
        _resetState.value = ResetUiState.Idle
    }

    /** Done 看完了，重置回 Idle（让 UI 收起 Done 弹窗/横幅） */
    fun acknowledgeResetDone() {
        _resetState.value = ResetUiState.Idle
    }

    private fun emitResetStatus(report: ResetReport) {
        _statusMessage.value = if (report.allSucceeded) {
            "已清除全部数据，建议重启 App 让闹钟缓存失效"
        } else {
            "部分步骤失败：db=${report.databaseCleared} ds=${report.datastoreCleared} " +
                "att=${report.attachmentsCleared} avt=${report.avatarsCleared} " +
                "avtFail=${report.avatarDeleteFailures}"
        }
    }

    fun dismissStatusMessage() {
        _statusMessage.value = null
    }

    fun exportNow(outputStream: java.io.OutputStream, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            val payloadResult = withContext(Dispatchers.IO) { serializer.snapshot() }
            if (payloadResult is BackupResult.Failure) {
                _statusMessage.value = "备份失败：${payloadResult.message ?: payloadResult.error.name}"
                onComplete(false)
                return@launch
            }
            val payload = (payloadResult as BackupResult.Success).value
            // Phase 30 P7.1：按当前加密设置导出。
            // ⚠️ 拿不到密钥时 exporter 会直接失败（不会退化成明文备份）。
            val encryption = passphraseStore.currentEncryption()
            val result = try {
                withContext(Dispatchers.IO) { exporter.export(payload, outputStream, encryption) }
            } finally {
                // Phase 31：口令用完立刻擦掉，别在内存里留到 GC。
                // 导出器**不会**替我们擦（那是调用方的缓冲区，导出器无权改）。
                (encryption as? BackupEncryption.Passphrase)?.wipe()
            }
            when (result) {
                is BackupResult.Success -> {
                    repository.setLastBackupAt(System.currentTimeMillis())
                    // ⚠️ 导出成功**不等于内容完整** —— 超限被跳过的大附件必须说给用户听，
                    // 否则他换机恢复后才发现附件没了，还会以为备份是全的。
                    val skipped = result.value.skippedAttachments
                    val recordCount = payload.totalRecordCount
                    val skippedCount = skipped.size
                    val limitText = BackupLimits.describeBytes(BackupLimits.MAX_ATTACHMENT_BYTES)
                    _statusMessage.value = if (skipped.isEmpty()) {
                        "备份成功（$recordCount 条记录）"
                    } else {
                        "备份成功（$recordCount 条记录），但有 $skippedCount 个附件超过 $limitText，未包含在备份中。可单独分享这些大文件。"
                    }
                    onComplete(true)
                }
                is BackupResult.Failure -> {
                    _statusMessage.value = "导出失败：${result.message ?: result.error.name}"
                    onComplete(false)
                }
            }
        }
    }

    // ==================== Phase 30 P7.1：备份加密设置 ====================

    /**
     * 开启「口令加密」。
     *
     * @param passphrase 用户输入的口令（**不落明文**）
     * @param confirm 二次确认的口令
     */
    fun enablePassphraseEncryption(passphrase: String, confirm: String) {
        viewModelScope.launch {
            when {
                passphrase.isBlank() -> {
                    _statusMessage.value = "口令不能为空"
                }
                passphrase != confirm -> {
                    _statusMessage.value = "两次输入的口令不一致"
                }
                passphrase.length < MIN_PASSPHRASE_LENGTH -> {
                    _statusMessage.value = "口令至少需要 $MIN_PASSPHRASE_LENGTH 位"
                }
                else -> {
                    val ok = passphraseStore.enableWithPassphrase(passphrase.toCharArray())
                    _statusMessage.value = if (ok) {
                        "已开启备份加密（口令模式）"
                    } else {
                        "开启失败：无法访问系统密钥库"
                    }
                }
            }
        }
    }

    /**
     * 开启「免口令加密」（Android Keystore 设备密钥）。
     *
     * 这种备份**只能在这台设备上恢复** —— 密钥在 Keystore 里，换设备就没了。
     * 所以 UI 上要写清楚。
     */
    fun enableDeviceKeyEncryption() {
        viewModelScope.launch {
            val ok = passphraseStore.enableWithDeviceKey()
            _statusMessage.value = if (ok) {
                "已开启备份加密（免口令，仅本机密钥）"
            } else {
                "开启失败：无法访问系统密钥库"
            }
        }
    }

    /** 关闭备份加密（以后备份都是明文 ZIP；已有的加密备份不受影响） */
    fun disableBackupEncryption() {
        viewModelScope.launch {
            passphraseStore.disable()
            _statusMessage.value = "已关闭备份加密"
        }
    }

    fun importNow(inputStream: java.io.InputStream, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { importer.import(inputStream) }
            when (result) {
                is BackupResult.Success -> {
                    _statusMessage.value = "恢复成功（${result.value.totalRecordCount} 条记录）"
                    onComplete(true)
                }
                is BackupResult.Failure -> {
                    _statusMessage.value = "恢复失败：${result.message ?: result.error.name}"
                    onComplete(false)
                }
            }
        }
    }

    /**
     * 合并 autoBackup + folderUri + lastBackupAt + 加密设置 成一个 UI 状态
     */
    private fun combineBackupFlows(): kotlinx.coroutines.flow.Flow<BackupPreferencesUi> =
        kotlinx.coroutines.flow.combine(
            repository.autoBackupEnabled,
            repository.backupFolderUri,
            repository.lastBackupAt,
            passphraseStore.settings,
        ) { enabled, uri, lastAt, encryption ->
            BackupPreferencesUi(
                autoBackupEnabled = enabled,
                backupFolderUri = uri,
                lastBackupAt = lastAt,
                encryptionEnabled = encryption.enabled,
                encryptionMode = encryption.mode,
                encryptionHasPassphrase = encryption.hasPassphrase,
            )
        }

    /**
     * Phase 8 Sub-step 8：合并 4 个 holiday Flow + 一次性的 maxYear 查询。
     *
     * - 4 个 Flow 任意变化都触发重算
     * - maxYear 通过 HolidayRepository.getMaxYear() 一次取（不参与 reactive flow,
     *   因为表内容主要在数据库 seed / 恢复备份时变化,日常使用固定）
     */
    private fun combineHolidayFlows(): kotlinx.coroutines.flow.Flow<HolidayPreferencesUi> =
        kotlinx.coroutines.flow.combine(
            repository.holidayAvoidEnabled,
            repository.holidayEveningReminderEnabled,
            repository.holidayEveningHour,
            repository.holidayEveningMinute,
        ) { avoidEnabled, eveningEnabled, hour, minute ->
            val maxYear = holidayRepository.getMaxYear()
            HolidayPreferencesUi(
                avoidEnabled = avoidEnabled,
                eveningEnabled = eveningEnabled,
                eveningHour = hour,
                eveningMinute = minute,
                maxYear = maxYear,
            )
        }
}

/** 备份偏好 UI 状态 */
data class BackupPreferencesUi(
    val autoBackupEnabled: Boolean = false,
    val backupFolderUri: String = "",
    val lastBackupAt: Long = 0L,
    // ===== Phase 30 P7.1：备份加密 =====
    /** 备份是否加密 */
    val encryptionEnabled: Boolean = false,
    /** 加密模式：口令 / 免口令（本机密钥） */
    val encryptionMode: BackupEncryptionMode = BackupEncryptionMode.PASSPHRASE,
    /** 是否已经设置过口令（口令模式下用来提示「还没设口令」） */
    val encryptionHasPassphrase: Boolean = false,
) {
    val hasFolderSelected: Boolean get() = backupFolderUri.isNotBlank()
    val neverBackedUp: Boolean get() = lastBackupAt == 0L

    /** 加密已开但没设口令 → 不能备份（宁可失败也不要写出明文） */
    val encryptionReady: Boolean
        get() = !encryptionEnabled ||
            (encryptionMode == BackupEncryptionMode.DEVICE_KEY || encryptionHasPassphrase)
}

/**
 * Phase 8 Sub-step 8：节假日 / 智能提醒 偏好 UI 状态
 */
data class HolidayPreferencesUi(
    val avoidEnabled: Boolean = true,
    val eveningEnabled: Boolean = true,
    val eveningHour: Int = 21,
    val eveningMinute: Int = 0,
    val maxYear: Int? = null,
) {
    /** 把 hour/minute 格式化为 "HH:mm" */
    val eveningTimeLabel: String
        get() = "%02d:%02d".format(eveningHour, eveningMinute)

    /** 当前年份（设备本地时钟） */
    val currentYear: Int
        get() = LocalDate.now().year

    /** 是否需要提示用户联网同步（当前年 > 本地数据最大年） */
    val needsSync: Boolean
        get() = maxYear != null && currentYear > maxYear
}

/**
 * Phase 30 P7.1：备份口令的最短长度。
 *
 * 6 位是「能挡住随手翻看」的下限 —— 再短就基本等于没有口令
 * （4 位数字只有 1 万种组合，拿到密文的人暴力枚举一下就破了）。
 * 真正的强度还是要靠用户自己用长口令，这里只是拦住明显太弱的。
 */
private const val MIN_PASSPHRASE_LENGTH = 6
