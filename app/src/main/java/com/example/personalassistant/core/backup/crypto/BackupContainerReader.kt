package com.example.personalassistant.core.backup.crypto

import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupLimits
import com.example.personalassistant.core.backup.model.BackupResult
import com.example.personalassistant.core.backup.model.BackupTooLargeException
import java.io.InputStream
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 30 P7.1：备份文件的**统一读取入口**。
 *
 * ## 为什么要有这一个类
 * 备份有两条读路径（整表替换 / 预览后导入），以前它们各自
 * 「`ZipInputStream` → 校验 → 解码」，于是加密也得接两遍。
 * 现在两条路径都只调 [readPlainZip] 拿明文 ZIP 字节，
 * 后面该怎么解还是怎么解 —— **明文老备份的路径一个字都没改**。
 *
 * ## 分流只靠魔数
 * manifest 在加密区里，解密前读不到，所以只能看文件头。
 * - 前 8 字节是 `CYRNBK01` → 加密容器 → 解密
 * - 否则 → 明文 ZIP → **原样返回，一个字节都不动**
 *
 * ## 解密在事务外
 * 本方法只做「读文件 + 解密」，不碰 Room。
 * 调用方拿到明文 ZIP 字节后才开始解码与写库事务 ——
 * 免得整个加密包进 SQLite 事务里把主线程卡死。
 */
@Singleton
class BackupContainerReader @Inject constructor(
    private val keySource: BackupKeySource,
) {

    /**
     * 读入备份文件 → 返回**明文 ZIP** 字节。
     *
     * @param input 备份文件流（明文 ZIP 或加密容器都行）
     */
    suspend fun readPlainZip(input: InputStream): BackupResult<ByteArray> {
        // Phase 2.8：限量读。
        // 以前是 `input.readBytes()` —— 整份文件无上限地进内存。
        // 一个几百 MB 的文件就能把手机撑到 OOM，用户看到的现象是「App 被杀掉」，
        // 跟「这个备份有问题」八竿子打不着。
        val bytes = try {
            BackupLimits.readAtMost(input, BackupLimits.MAX_FILE_BYTES)
        } catch (e: BackupTooLargeException) {
            return BackupResult.Failure(
                BackupError.BACKUP_TOO_LARGE,
                "备份文件过大（上限 ${BackupLimits.describeBytes(BackupLimits.MAX_FILE_BYTES)}），无法导入",
            )
        } catch (t: Throwable) {
            return BackupResult.Failure(
                BackupError.IO_ERROR,
                "读取备份文件失败：${t.message ?: t::class.java.simpleName}",
            )
        }

        // ===== 明文老备份：原样返回，一个字节都不改 =====
        if (!BackupContainer.isEncrypted(bytes)) {
            return BackupResult.Success(bytes)
        }

        // ===== 加密容器 =====
        val header = try {
            BackupContainer.readHeader(bytes)
        } catch (t: Throwable) {
            return BackupResult.Failure(
                BackupError.INVALID_ZIP,
                "备份文件头损坏：${t.message ?: t::class.java.simpleName}",
            )
        }

        val key: SecretKey = if (header.usesPassphrase) {
            // 口令模式：按头里的盐 + 迭代数派生
            val passphrase = keySource.currentPassphrase()
            if (passphrase == null) {
                return BackupResult.Failure(
                    BackupError.PASSPHRASE_REQUIRED,
                    "这个备份需要口令，但当前设备上没有可用的口令",
                )
            }
            try {
                BackupCrypto.deriveKey(passphrase, header.salt, header.iterations)
            } finally {
                passphrase.fill('\u0000')
            }
        } else {
            // 免口令模式：设备密钥（不可导出，只能本机解）
            keySource.deviceKey()
                ?: return BackupResult.Failure(
                    BackupError.PASSPHRASE_REQUIRED,
                    "这个备份用本机密钥加密，当前设备上没有对应的密钥",
                )
        }

        return try {
            BackupResult.Success(BackupContainer.unwrap(bytes, key))
        } catch (t: Throwable) {
            // GCM tag 校验失败 = 口令不对 / 文件被改过 —— 两种情况都归到这里
            BackupResult.Failure(
                BackupError.DECRYPT_FAILED,
                "解密失败：口令不对，或备份文件已损坏",
            )
        }
    }
}
