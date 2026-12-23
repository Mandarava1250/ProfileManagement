package com.example.personalassistant.feature.timetable.presentation.record

import androidx.annotation.StringRes
import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GpaRule
import com.example.personalassistant.feature.timetable.domain.model.CourseRecord
import com.example.personalassistant.feature.timetable.domain.usecase.CourseRecordComparison

/**
 * 成绩记录页 UI 状态
 *
 * ## 为什么对比状态要单独一个类型
 *
 * 「初学 vs 现有」这件事有**三种**状态，不是两种：
 * - 一条记录都没有 → 还没录过成绩
 * - 只有一条记录 → 录过，但**没有「初学」和「现有」两份可比**
 * - 至少两条记录 → 可以比
 *
 * 前两种如果都塞进「comparison == null」，UI 就只能显示一句笼统的「暂无」，
 * 用户不知道自己该去录第二条还是第一条。分开表达，UI 才能给出**明确的中文状态**。
 *
 * @param isLoading 首屏还在拉数据
 * @param courseId 当前课程 id
 * @param courseName 课程名（列表标题用）
 * @param records 全部记录（**按 recordedAt 倒序** —— 最新的在最上）
 * @param comparison 对比状态
 * @param editor 正在编辑的记录（null = 编辑器关闭）
 * @param pendingDelete 待确认删除的记录（null = 没有待确认的）
 * @param errorMessage 页面级错误（保存 / 删除失败等）
 */
data class CourseRecordUiState(
    val isLoading: Boolean = false,
    val courseId: Long = 0L,
    val courseName: String = "",
    val records: List<CourseRecord> = emptyList(),
    val comparison: CourseRecordComparisonState = CourseRecordComparisonState.NoRecord,
    val editor: CourseRecordEditorState? = null,
    val pendingDelete: CourseRecord? = null,
    val errorMessage: String? = null,
    val gpaRule: GpaRule = GpaRule.DEFAULT,
)

/**
 * 「初学 vs 现有」的对比状态
 *
 * [CourseRecordComparison] 只在**真的能比**的时候才有值（至少两条记录）。
 * 「一条记录」的情况单独用 [SingleRecord] 表达 —— 那时初学 = 现有，
 * 两个差都是 0，但那是「只考过一次」而不是「进退步为零」，混为一谈会误导用户。
 */
sealed interface CourseRecordComparisonState {

    /** 一条记录都没有 */
    data object NoRecord : CourseRecordComparisonState

    /** 只有一条记录 —— 没有「初学」和「现有」两份可比 */
    data object SingleRecord : CourseRecordComparisonState

    /** 至少两条记录，可以对比 */
    data class Comparable(val comparison: CourseRecordComparison) : CourseRecordComparisonState
}

/**
 * 成绩记录编辑器的状态（新增 / 修改共用）
 *
 * 分数与学分用**字符串**存，而不是 Double：
 * 输入框要能显示用户正在敲的「」「8.」「88.」这些半成品，
 * 存成 Double 的话空串会变成 0，反而看不出「还没填」。
 *
 * @param id 记录 id（0 = 新增）
 * @param scoreText 百分制分数（0~100）
 * @param creditText 学分
 * @param type 记录类型
 * @param recordedAt 记录时间（毫秒时间戳）
 * @param note 备注
 * @param scoreError 分数的错误（就近显示在输入框下；**字符串资源 id**，文案统一放 strings.xml）
 * @param creditError 学分的错误（同上）
 */
data class CourseRecordEditorState(
    val id: Long = 0L,
    val scoreText: String = "",
    val creditText: String = "",
    val type: CourseRecordType = CourseRecordType.INITIAL,
    val recordedAt: Long = 0L,
    val note: String = "",
    @StringRes val scoreError: Int? = null,
    @StringRes val creditError: Int? = null,
) {
    /** 是修改（已有 id）还是新增 */
    val isEditing: Boolean get() = id != 0L
}

/**
 * 数字 → 文本：整数值不带小数点（4 → "4"，4.5 → "4.5"）
 *
 * 放在这一层（而不是各自私有）是因为 ViewModel 的编辑器回填与 UI 的展示
 * 要用**同一个**格式 —— 两边写法不一样，用户会看到「保存前 4.5、保存后 4.50」。
 */
internal fun formatDecimal(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else "%.2f".format(value).trimEnd('0').trimEnd('.')

/**
 * 带符号的差值文案
 *
 * 退步（差为负）就显示负数 —— **如实呈现**，不粉饰成「进步」。
 * 正数带 "+" 号，用户一眼能看出方向。
 */
internal fun formatSignedDiff(value: Double): String = when {
    value > 0.0 -> "+" + "%.1f".format(value)
    value < 0.0 -> "%.1f".format(value)
    else -> "0.0"
}
