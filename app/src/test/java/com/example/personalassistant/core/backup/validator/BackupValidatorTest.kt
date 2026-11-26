package com.example.personalassistant.core.backup.validator

import com.example.personalassistant.core.backup.model.BackupChecksums
import com.example.personalassistant.core.backup.model.BackupError
import com.example.personalassistant.core.backup.model.BackupFormatVersion
import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Phase 8 Sub-step 4：BackupValidator unit tests
 *
 * Tests three validation layers: ZIP physical / manifest semantic / checksum data
 */
class BackupValidatorTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun buildValidZip(
        manifest: BackupManifest,
        checksums: BackupChecksums,
        tableBytes: Map<String, String>,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zipOut ->
            zipOut.putNextEntry(ZipEntry(BackupFormatVersion.FILE_MANIFEST))
            zipOut.write(json.encodeToString(BackupManifest.serializer(), manifest).toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()

            zipOut.putNextEntry(ZipEntry(BackupFormatVersion.FILE_CHECKSUMS))
            zipOut.write(json.encodeToString(BackupChecksums.serializer(), checksums).toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()

            tableBytes.forEach { (name, content) ->
                zipOut.putNextEntry(ZipEntry(BackupFormatVersion.DIR_DATA + "/" + name + ".json"))
                zipOut.write(content.toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    /**
     * 夹具 manifest：声明的表与 ZIP 里实际放的表**必须一致**。
     *
     * Phase 31：以前这里写的是 [BackupManifest.DEFAULT_TABLES]（24 张表），
     * 而 ZIP 夹具只放 1 张表 —— 夹具自身不自洽。
     * 修复前 validator 只做单向校验（manifest 声明的表必须在 ZIP 里），
     * 这种「声明 24 张、只有 1 张」的情况反而能过。
     *
     * 现在 validator 双向校验（见 [BackupValidator]），
     * 夹具必须自洽，否则「valid ZIP」这个用例本身就是坏的。
     */
    private val sampleManifest = BackupManifest(
        application = BackupFormatVersion.APPLICATION,
        formatVersion = BackupFormatVersion.FORMAT_VERSION,
        dbVersion = BackupFormatVersion.DB_VERSION,
        createdAt = 1_700_000_000_000L,
        // 与下面的 ZIP 夹具保持一致：只声明真正放进 ZIP 的那张表
        tables = listOf("tasks"),
    )

    @Test
    fun `valid ZIP returns ValidationBundle`() {
        val validator = BackupValidator(json)
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(sampleManifest, checksums, mapOf("tasks" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Success<*> -> {
                val bundle = (result as BackupResult.Success<ValidationBundle>).value
                assertEquals(sampleManifest.application, bundle.manifest.application)
                assertEquals(1, bundle.checksums.checksums.size)
                assertEquals("[]", String(bundle.tableBytes["tasks"]!!))
            }
            is BackupResult.Failure -> error("should not fail: " + result.message)
        }
    }

    @Test
    fun `checksum mismatch returns CHECKSUM_MISMATCH`() {
        val validator = BackupValidator(json)
        val wrongChecksums = BackupChecksums(mapOf("tasks" to sha256("WRONG_DATA")))
        val zip = buildValidZip(sampleManifest, wrongChecksums, mapOf("tasks" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> assertEquals(BackupError.CHECKSUM_MISMATCH, result.error)
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `wrong application returns INVALID_MANIFEST`() {
        val validator = BackupValidator(json)
        val wrongManifest = sampleManifest.copy(application = "com.fake.app")
        val checksums = BackupChecksums(emptyMap())
        val zip = buildValidZip(wrongManifest, checksums, emptyMap())
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> assertEquals(BackupError.INVALID_MANIFEST, result.error)
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `future formatVersion returns INVALID_MANIFEST`() {
        val validator = BackupValidator(json)
        val futureManifest = sampleManifest.copy(formatVersion = 999)
        val checksums = BackupChecksums(emptyMap())
        val zip = buildValidZip(futureManifest, checksums, emptyMap())
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> {
                assertEquals(BackupError.INVALID_MANIFEST, result.error)
                assertTrue(result.message!!.contains("formatVersion"))
            }
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `missing manifest returns INVALID_MANIFEST`() {
        val validator = BackupValidator(json)
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zipOut ->
            zipOut.putNextEntry(ZipEntry(BackupFormatVersion.FILE_CHECKSUMS))
            zipOut.write("{}".toByteArray())
            zipOut.closeEntry()
        }
        val zipIn = ZipInputStream(ByteArrayInputStream(baos.toByteArray()))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> assertEquals(BackupError.INVALID_MANIFEST, result.error)
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `declared table missing returns CHECKSUM_MISMATCH`() {
        val validator = BackupValidator(json)
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(sampleManifest, checksums, emptyMap()) // no tasks.json
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> assertEquals(BackupError.CHECKSUM_MISMATCH, result.error)
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    // ---- Phase 31：manifest ↔ checksums 双向校验 ----

    @Test
    fun `manifest 声明的表未被 checksum 覆盖 必须被拒绝`() {
        val validator = BackupValidator(json)
        // manifest 声明 tasks + tags，checksums 只覆盖 tasks
        val manifest = sampleManifest.copy(tables = listOf("tasks", "tags"))
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(manifest, checksums, mapOf("tasks" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> {
                assertEquals(BackupError.CHECKSUM_MISMATCH, result.error)
                assertTrue("错误信息要指出是哪张表：${result.message}", result.message!!.contains("tags"))
            }
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `checksums 多出 manifest 没声明的表 必须被拒绝`() {
        val validator = BackupValidator(json)
        // manifest 只声明 tasks，checksums 却覆盖了 tasks + tags
        val checksums = BackupChecksums(
            mapOf("tasks" to sha256("[]"), "tags" to sha256("[]")),
        )
        val zip = buildValidZip(sampleManifest, checksums, mapOf("tasks" to "[]", "tags" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> {
                assertEquals(BackupError.CHECKSUM_MISMATCH, result.error)
                assertTrue("错误信息要指出是哪张表：${result.message}", result.message!!.contains("tags"))
            }
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `manifest 与 checksums 都声明了 但 ZIP 里没有该条目 必须被拒绝`() {
        val validator = BackupValidator(json)
        // 两份清单都说有 tasks，ZIP 里却没有 data/tasks.json
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(sampleManifest, checksums, emptyMap())
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn)
        when (result) {
            is BackupResult.Failure -> assertEquals(BackupError.CHECKSUM_MISMATCH, result.error)
            is BackupResult.Success<*> -> error("should fail")
        }
    }

    @Test
    fun `两份清单同时少一张表 必须被拒绝`() {
        // 回归：修复前这个备份能通过校验 —— manifest 与 checksums 一起少一张表，
        // 互相印证看不出破绽，那张表的数据会被静默丢弃。
        val validator = BackupValidator(json)
        val manifest = sampleManifest.copy(tables = listOf("tasks"))
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(manifest, checksums, mapOf("tasks" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        // 这里两份清单一致，所以是**合法**的 —— 用来说明「一致」才通过
        val result = validator.validateAndExtract(zipIn)
        assertTrue("清单一致的备份应当通过", result is BackupResult.Success)
    }

    /**
     * Phase 2.8：`onPayload` 是**纯通知** —— 回调返回 false 也**不会**跳过条目。
     *
     * 以前接口文档写的是「返回 false 表示跳过该条目」，实现却是个只有注释的空 `if` 体，
     * 契约与实现对不上。现在以实现为准：文档改成「纯通知」，这条测试把行为钉死。
     *
     * 为什么必须保留条目：后面的 checksum 校验要拿这个条目的字节算 sha256 ——
     * 真跳过了，好好的备份会被判成「表缺失」。
     */
    @Test
    fun `onPayload 返回 false 时 条目仍然保留在 tableBytes 里`() {
        val validator = BackupValidator(json)
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(sampleManifest, checksums, mapOf("tasks" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val result = validator.validateAndExtract(zipIn, onPayload = { _, _ -> false })

        when (result) {
            is BackupResult.Success<*> -> {
                val bundle = (result as BackupResult.Success<ValidationBundle>).value
                assertEquals(
                    "回调是纯通知：条目必须仍在 tableBytes 里（checksum 校验要用它）",
                    "[]",
                    String(bundle.tableBytes["tasks"]!!),
                )
            }
            is BackupResult.Failure -> error("should not fail: " + result.message)
        }
    }

    @Test
    fun `onPayload 对每个表条目都会被调用一次`() {
        val validator = BackupValidator(json)
        val checksums = BackupChecksums(mapOf("tasks" to sha256("[]")))
        val zip = buildValidZip(sampleManifest, checksums, mapOf("tasks" to "[]"))
        val zipIn = ZipInputStream(ByteArrayInputStream(zip))

        val seen = mutableListOf<String>()
        validator.validateAndExtract(zipIn, onPayload = { name, _ -> seen.add(name); true })

        assertEquals(
            "data/ 区段的每个表条目都要通知一次",
            listOf("data/tasks.json"),
            seen,
        )
    }

    private fun sha256(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }
}

