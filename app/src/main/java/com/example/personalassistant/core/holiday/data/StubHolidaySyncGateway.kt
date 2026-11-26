package com.example.personalassistant.core.holiday.data

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 8 Sub-step 7：Stub 同步网关
 *
 * 当前 Phase 不发起任何网络请求。
 * 原因：Sub-step 7 边界确认时已说明「网络同步仅占位框架」。
 *
 * 未来实现路径：
 * 1. 选定数据源（如 Calendarific API、国务院放假通知 JSON）
 * 2. 在 OkHttp + Retrofit 模块加 HTTP 客户端
 * 3. 解析响应 → 转换成 [com.example.personalassistant.core.holiday.model.HolidayEntity]
 * 4. 用 Hilt @Binds 把 [HolidaySyncGateway] 绑定到真实现，替换本 Stub
 *
 * ## Phase 31：**不再谎报成功**
 *
 * 修复前 [sync] 无论有没有真的拉数据，一律返回 `true` ——
 * UI 收到后显示「节假日数据已同步（$year）」。
 *
 * 但实际上**一个字节都没同步**：
 * 用户点了「同步节假日数据」，看到成功提示，
 * 然后发现新一年的假期数据**根本没出现**，
 * 还会以为是 App 出 bug 了。
 *
 * 这属于「UI 说谎」——比报错更糟，因为用户不会再去排查。
 *
 * 现在如实返回 `false`（= 没同步成功），
 * 由 [com.example.personalassistant.feature.settings.SettingsViewModel]
 * 区分「网络同步暂未启用」与「真失败」，给用户一个能行动的提示。
 */
@Singleton
class StubHolidaySyncGateway @Inject constructor() : HolidaySyncGateway {
    override suspend fun sync(year: Int): Boolean {
        // Phase 31：如实返回 false —— 本 Stub 没有真正的同步能力。
        // 不要改回 true，那会让 UI 显示「已同步」而实际什么都没发生。
        return false
    }
}