package com.example.personalassistant.core.backup.model

/**
 * Phase 8 Sub-step 4：备份 / 恢复操作的密封结果
 *
 * 携带具体错误码（用于 UI 展示 + 日志）和上下文信息。
 * 不引入 throw / try-catch 让上层显式处理每一种失败模式。
 */
sealed class BackupResult<out T> {
    data class Success<T>(val value: T) : BackupResult<T>()

    /** 备份/恢复过程失败（IO、解析、数据库错误等）*/
    data class Failure(val error: BackupError, val message: String? = null) : BackupResult<Nothing>()

    inline fun <R> map(transform: (T) -> R): BackupResult<R> = when (this) {
        is Success -> Success(transform(value))
        is Failure -> this
    }
}

/**
 * 备份错误分类。
 *
 * - 备份侧（[BACKUP_*]）：写 ZIP / 序列化 / 写 SAF 时失败
 * - 恢复侧（[RESTORE_*]）：读 ZIP / 解析 / 写 Room 时失败
 * - 设置侧（[PREF_*]）：DataStore 读写失败
 */
enum class BackupError {
    // ===== 通用 =====
    /** IO 错误（SAF 读写 / 文件不存在 / 权限不足）*/
    IO_ERROR,

    // ===== 备份（导出）=====
    /** 序列化失败（kotlinx-serialization 解析 / 编码异常）*/
    SERIALIZATION_FAILED,
    /** 写入 SAF 失败（用户取消 / 路径不可写）*/
    EXPORT_FAILED,

    // ===== 恢复（导入）=====
    /** ZIP 格式损坏 / 解析失败 */
    INVALID_ZIP,
    /** manifest 校验失败（格式版本不匹配 / 应用包名错 / 字段缺失）*/
    INVALID_MANIFEST,
    /** checksum 校验失败（表 JSON 被篡改）*/
    CHECKSUM_MISMATCH,
    /** 数据库写入失败（事务回滚）*/
    IMPORT_FAILED,

    /**
     * Phase 2.8：备份**内容过大**（超出 [BackupLimits] 里的体积上限）。
     *
     * 单独一个码，不跟 [INVALID_ZIP] 混：
     * 「文件太大」和「文件坏了」给用户的提示不一样 ——
     * 前者要用户「少存点数据 / 挑个小的备份」，后者要用户「重新导一次」。
     * 混成一个码，用户只会看到「备份文件损坏」，然后去反复重试一个根本重试不好的文件。
     *
     * 上限与防 zip bomb 的语义见 [BackupLimits]。
     */
    BACKUP_TOO_LARGE,

    // ===== 加密（Phase 30 P7.1）=====
    /**
     * 备份是加密的，但当前设备拿不到对应密钥
     * （口令没设 / Keystore 密钥失效 / 备份是别的设备用设备密钥做的）。
     *
     * 单独一个码，不跟 [DECRYPT_FAILED] 混：前者是「你得给我口令」，
     * 后者是「你给的口令不对」—— UI 提示要不一样。
     */
    PASSPHRASE_REQUIRED,
    /** 解密失败（GCM tag 校验不过 = 口令不对或文件被改过）*/
    DECRYPT_FAILED,

    // ===== 偏好 =====
    /** DataStore 读写失败 */
    PREF_READ_FAILED,
    PREF_WRITE_FAILED,
}
