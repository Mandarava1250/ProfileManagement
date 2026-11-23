package com.example.personalassistant.feature.timetable.data.mapper

import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType

/**
 * 课时例外的实体 ↔ 领域模型转换（Phase 30 P6）
 *
 * 与 [CourseMappers] 同风格：顶层扩展函数，方便 `import ...data.mapper.toDomain`。
 */

/** 实体 → 领域模型 */
fun CourseSessionExceptionEntity.toDomain(): CourseSessionException = CourseSessionException(
    id = id,
    courseId = courseId,
    date = date,
    type = CourseSessionExceptionType.fromCode(type),
    movedToDate = movedToDate,
    movedStartTime = movedStartTime,
    movedEndTime = movedEndTime,
    note = note,
)

/** 领域模型 → 实体 */
fun CourseSessionException.toEntity(): CourseSessionExceptionEntity = CourseSessionExceptionEntity(
    id = id,
    courseId = courseId,
    date = date,
    type = type.code,
    movedToDate = movedToDate,
    movedStartTime = movedStartTime,
    movedEndTime = movedEndTime,
    note = note,
)
