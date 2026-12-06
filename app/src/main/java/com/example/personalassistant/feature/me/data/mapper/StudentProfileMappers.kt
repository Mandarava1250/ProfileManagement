package com.example.personalassistant.feature.me.data.mapper

import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.me.data.local.StudentProfileEntity
import com.example.personalassistant.feature.me.domain.model.StudentProfile
import android.util.Log
import kotlinx.serialization.json.Json

/** 日志 TAG */
private const val TAG = "StudentProfileMappers"

/**
 * 解析 GPA 规则 JSON；空串 / null → 默认 4.0 制
 *
 * 之所以接受 null：`gpaRuleJson` 是 `ALTER TABLE ADD COLUMN` 加出来的列，
 * SQLite 的 ADD COLUMN 不附带 NOT NULL 约束 → 该列天生 nullable →
 * Entity 侧也必须是 `String?`（否则 Room schema 校验不过）。
 * 业务语义上永远拿不到 null 的坏值：null 与空串等价，都落回默认规则。
 */
private fun parseGpaRule(json: String?): GpaRule = if (json.isNullOrBlank()) {
    GpaRule.DEFAULT
} else {
    // Phase 32 G8：解析失败**不再静默**。
    //
    // 用户在 GPA 规则页辛辛苦苦配的百分制→绩点换算表，一旦因为 JSON 损坏
    // 而悄悄回落到 4.0 制，他看到的 GPA 全变了，却完全找不到原因。
    // 至少要留下一条痕迹 —— 静默回落是这个功能最坏的失败方式。
    runCatching { Json.decodeFromString<GpaRule>(json) }
        .onFailure { Log.w(TAG, "GPA 规则 JSON 解析失败，回落到默认规则（用户自定义的规则已丢失）", it) }
        .getOrDefault(GpaRule.DEFAULT)
}

private fun encodeGpaRule(rule: GpaRule): String =
    Json.encodeToString(GpaRule.serializer(), rule)

internal fun StudentProfileEntity.toDomain(): StudentProfile = StudentProfile(
    accountId = accountId,
    gpaTarget = gpaTarget,
    resumeText = resumeText,
    gpaRule = parseGpaRule(gpaRuleJson),
    updatedAt = updatedAt,
)

internal fun StudentProfile.toEntity(): StudentProfileEntity = StudentProfileEntity(
    accountId = accountId,
    gpaTarget = gpaTarget,
    resumeText = resumeText,
    gpaRuleJson = encodeGpaRule(gpaRule),
    updatedAt = updatedAt,
)
