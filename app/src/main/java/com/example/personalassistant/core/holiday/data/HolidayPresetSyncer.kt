package com.example.personalassistant.core.holiday.data

import android.util.Log
import com.example.personalassistant.core.holiday.model.PresetHolidays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 31：节假日预置数据的**幂等同步**。
 *
 * ## 为什么需要它
 *
 * 修复前，预置数据只在 `DatabaseCallback.onCreate` 里 seed 一次 ——
 * 也就是**数据库文件首次创建时**（首次安装）。
 *
 * 后果：**已装用户永远拿不到修正后的数据**。
 *
 * 比如 2026 春节块整体错位一天、少两天，2025/2026 的多个放假区间缺一半，
 * 2026-09-27 被错标成补班日 ——
 * 这些都是**数据层面的错**，而 seed 只在首次安装时跑，
 * 老用户升级 App 后，库里的错数据一条都不会被纠正。
 *
 * 更糟的是 `HolidayDao.insertAll` 用的是 `OnConflictStrategy.IGNORE`：
 * 已存在的 (dateEpochDay, type) 会被跳过，
 * 所以即使补一次 seed，**错的那条也改不回来**（只会补上缺失的那几条）。
 *
 * ## 本类的做法：整年替换
 *
 * 对 [PresetHolidays.YEAR_RANGE] 覆盖的每一年：
 * 1. 先删掉该年**所有** holidays 行
 * 2. 再插入 [PresetHolidays] 里该年的数据
 *
 * 之所以敢「删掉重插」，是因为 holidays 表**没有用户可编辑路径** ——
 * 全仓库只有 [HolidayDao.insertAll] 一个写入口（seed 用），
 * 用户不能手动增删节假日。所以表内容完全由本类的预置数据决定，删了重插是安全的。
 *
 * ## 为什么幂等
 *
 * 每次 App 启动都会跑一遍，但：
 * - 内容不变 → 删了重插，结果一样，只是白跑一次（几百行，毫秒级）
 * - 内容变了（新增一年 / 修正数据）→ 自动生效
 *
 * 不做「按年检查缺失后补齐」那种增量逻辑，因为**增量逻辑修不了「多出来的错条目」**。
 * 整年替换才能同时解决「少」和「多」两个方向。
 *
 * ## 调用时机
 *
 * [com.example.personalassistant.PersonalAssistantApp.onCreate] 里异步调一次。
 * 放在 App 而不是 `DatabaseCallback.onOpen`，是因为 onOpen 在数据库每次打开时都触发，
 * 而 App 启动一次就够了。
 */
@Singleton
class HolidayPresetSyncer @Inject constructor(
    private val holidayDao: HolidayDao,
) {

    /**
     * 同步预置节假日数据。
     *
     * 幂等：重复调用结果一致。
     *
     * @return 实际写入的条数
     */
    suspend fun sync(): Int {
        var inserted = 0
        for (year in PresetHolidays.YEAR_RANGE) {
            val presets = PresetHolidays.PRESETS.filter { it.year == year }
            if (presets.isEmpty()) continue

            // 先清空该年，再整年写入。
            // 这样既能补上「缺失的条目」，也能清掉「多出来的错条目」。
            holidayDao.deleteByYear(year)
            val ids = holidayDao.insertAll(presets)
            inserted += ids.size

            Log.i(TAG, "节假日预置数据已同步：$year 年 ${presets.size} 条")
        }
        return inserted
    }

    companion object {
        private const val TAG = "HolidayPresetSyncer"
    }
}
