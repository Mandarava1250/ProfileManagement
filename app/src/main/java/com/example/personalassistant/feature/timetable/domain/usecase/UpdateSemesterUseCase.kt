package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.feature.timetable.domain.model.Semester
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import javax.inject.Inject

/**
 * 编辑已有学期：重命名 / 改起止日期。
 *
 * ## Phase 31：重命名路径的顺序（这里以前有个静默数据丢失）
 *
 * 学期 `name` 是 `courses` 表的引用（外键 `ON UPDATE CASCADE` + `ON DELETE SET NULL`）。
 * 修复前的流程是「先 upsert 学期 → 再迁移 Course 引用」，而 upsert 那时是 REPLACE：
 * 领域模型没有 id → `toEntity()` 产出 id=0 → REPLACE 撞 `name` 唯一索引 →
 * **先 DELETE 旧行** → `courses.semester` 被 SET NULL → 课程全丢 →
 * 紧接着的 `renameSemesterReferences(oldName → newName)` 已经无行可改（它们都是 NULL 了）。
 *
 * 修复后：
 * 1. 领域模型带 id → `existing.copy(...)` 保住 id → 落库走 **UPDATE**，不删行
 * 2. **先**迁移 Course 引用（oldName → newName）
 * 3. **再**UPDATE 学期的 name（id 不变）→ 唯一索引不冲突；
 *    且此时 courses 已指向 newName，`ON UPDATE CASCADE` 不会有多余动作
 *
 * ⚠️ 第 2 步必须在第 3 步之前：反过来先改 name 的话，
 * `ON UPDATE CASCADE` 会自动把 courses 改成 newName，随后第 2 步的
 * `WHERE semester = oldName` 匹配不到任何行（无害，但顺序明确更好读）。
 */
class UpdateSemesterUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    suspend operator fun invoke(
        oldName: String,
        newName: String,
        startDate: Long,
        endDate: Long,
    ) {
        require(newName.isNotBlank()) { "学期名称不能为空" }
        require(endDate >= startDate) { "结束日期不能早于开始日期" }

        val existing = repository.getSemesterByName(oldName)
            ?: throw IllegalArgumentException("学期不存在：$oldName")

        val trimmedNewName = newName.trim()
        if (trimmedNewName != oldName) {
            // 重命名到已存在的学期名 → 唯一索引会拒绝。明确报错，不静默覆盖。
            val conflict = repository.getSemesterByName(trimmedNewName)
            if (conflict != null && conflict.id != existing.id) {
                throw IllegalArgumentException("学期名称已存在：$trimmedNewName")
            }
        }

        // 1) 先迁移 Course 引用（这一步不依赖学期的 name 变化）
        if (trimmedNewName != oldName) {
            repository.renameSemesterReferences(oldName = oldName, newName = trimmedNewName)
        }

        // 2) 再落库：`existing.copy` 保住 id → UPDATE，不删行
        val updated = existing.copy(
            name = trimmedNewName,
            startDate = startDate,
            endDate = endDate,
        )
        repository.upsertSemester(updated)
    }
}
