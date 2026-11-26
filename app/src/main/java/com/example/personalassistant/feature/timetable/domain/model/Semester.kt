package com.example.personalassistant.feature.timetable.domain.model

/**
 * 学期领域模型
 *
 * - name 作为业务主键（如 "2024-2025-1"）
 * - isCurrent 在应用层保证全局唯一为 true
 *
 * ## Phase 31：为什么补了 `id`
 *
 * 以前这个模型**没有 id 字段** —— 于是 `Semester.toEntity()` 产出的行 id 恒为 0，
 * `SemesterDao.insert` 走 `REPLACE` 时撞上 `name` 唯一索引 → SQLite 先 DELETE 旧行
 * 再 INSERT 新行 → `courses.semester`（外键 `ON DELETE SET NULL`）被置空 →
 * **该学期所有课程从课表上消失，且再也归不回去**。
 *
 * 更麻烦的是「重命名」：`existing.copy(name = newName)` 因为模型无 id，
 * 插出来的是**新的一行**（新 id），旧行（oldName）仍留在库里 → 学期列表出现重名，
 * 且两行 `isCurrent=1` 时 `observeCurrent()`（`WHERE isCurrent = 1 LIMIT 1`）
 * 会命中 rowid 更小的旧行 → 当前学期仍是 oldName，而课程已被迁到 newName →
 * **当前学期视图一节课都没有**。
 *
 * 现在模型带上 id（`0L` = 新建，`>0` = 已有行），`copy()` 才真的能保住 id ——
 * [com.example.personalassistant.feature.timetable.domain.usecase.CreateSemesterUseCase]
 * 的注释「用 Semester.copy 不破坏 id（避免级联 FK 失效）」描述的意图这才成立。
 *
 * ⚠️ id 是**数据库行标识**，不是业务主键：业务主键仍是 name。
 * 备份格式不受影响 —— 备份序列化的是 [com.example.personalassistant.feature.timetable.data.local.SemesterEntity]，
 * 不是这个领域模型。
 */
data class Semester(
    /**
     * 数据库行 id。`0L` = 尚未落库的新学期；`>0` = 已有行（更新时必须原样带上，
     * 否则会走 INSERT 造出重复行）。
     */
    val id: Long = 0L,
    val name: String,
    val startDate: Long,
    val endDate: Long,
    val isCurrent: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    init {
        require(name.isNotBlank()) { "学期名称不能为空" }
        require(endDate >= startDate) { "学期结束日期不能早于开始日期" }
    }

    /** 是否是尚未落库的新行（决定走 insert 还是 update） */
    val isNew: Boolean get() = id <= 0L
}