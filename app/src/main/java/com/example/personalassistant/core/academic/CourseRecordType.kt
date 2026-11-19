package com.example.personalassistant.core.academic

/**
 * 成绩记录的类型（期初 / 期中 / 期末 / 补考）
 *
 * ## 为什么住在 `core/academic`
 *
 * 这个枚举有两个消费方，而它们互相不认识：
 * - **数据层**：`core/database/Migration_22_23.kt` 迁移老数据时写入 `type = "INITIAL"`
 * - **领域层**：`feature/timetable` 的 `CourseRecord` 领域模型用它表达「这条记录是哪一次考」
 *
 * 若把枚举放在 `feature/timetable`，迁移文件就得反向依赖 feature ——
 * 而迁移文件必须**自包含**（见 [com.example.personalassistant.core.database.Migration_19_20]
 * 的注释：迁移 SQL 不能跟着实体改动而变，否则已发布的迁移会静默变形）。
 * 若把枚举放在 `core/database`，领域模型就要反向依赖数据层，依赖方向就反了。
 *
 * `core/academic` 是唯一能让两边都向下依赖的位置 —— 和 [GpaRule] 住在同一个包是同一个道理。
 *
 * ## 为什么**存字符串**而不是存序号
 *
 * `course_records.type` 列存的是 `"INITIAL"` / `"MIDTERM"` / `"FINAL"` / `"MAKEUP"`，
 * 而不是 `0 / 1 / 2 / 3`。三个理由：
 *
 * 1. **备份 JSON 可读**：备份里 `"type": "FINAL"` 人一眼看懂，`"type": 2` 得查文档才知道是期末。
 * 2. **迁移成本低**：加一种新类型（将来有「实验成绩」之类）只是多一个字符串，
 *    不用给老行做「序号整体后移」的数据搬迁 —— 那是能把老用户成绩搞错的那种搬迁。
 * 3. **不需要查表**：没有 `course_record_types` 这张表，也就没有它带来的外键与导入顺序约束。
 *
 * 代价是「字符串可能被写坏」—— 所以读侧用 [fromStorage]，认不出来就返回 `null`，
 * 由领域层把它表达成「未知类型」，而不是硬猜一个类型（见
 * [com.example.personalassistant.feature.timetable.domain.model.CourseRecord]）。
 */
enum class CourseRecordType(val storageValue: String) {

    /** 期初（第一次摸底 / 开课时的成绩） */
    INITIAL("INITIAL"),

    /** 期中 */
    MIDTERM("MIDTERM"),

    /** 期末 */
    FINAL("FINAL"),

    /** 补考 */
    MAKEUP("MAKEUP"),
    ;

    companion object {

        /**
         * 把库里存的字符串还原成枚举
         *
         * 认不出来（老备份被手改过、未来的新版本写了新类型）返回 `null` ——
         * **不猜**：猜错类型会让「初学成绩」的判定整个跑偏，
         * 而返回 `null` 只是让这一条记录在对比里不参与「初学」候选，仅此而已。
         */
        fun fromStorage(value: String): CourseRecordType? =
            values().firstOrNull { it.storageValue == value }
    }
}
