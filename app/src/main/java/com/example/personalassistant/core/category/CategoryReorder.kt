package com.example.personalassistant.core.category

/**
 * 分类拖拽排序的**纯算法**（Phase 32 C2）
 *
 * ## 为什么把它抽出来
 *
 * 原来这段逻辑埋在 `FinanceRepositoryImpl.reorderCategories` 里（数据库调用夹在中间），
 * 想验证「拖拽后的顺序到底对不对」就只能连着数据库一起跑。
 * 抽成纯函数后，排序规则可以脱离 Room 直接断言。
 *
 * ## 规则
 *
 * 1. 只接受属于本组的 id —— 调用方传了别的组/别的账户的 id，直接丢掉
 * 2. 本轮没被拖到的分类，按**原相对顺序**补到末尾 —— 保证一个都不丢
 * 3. 结果是组内完整的顺序，落库时再重编号成 `0,1,2,…`
 */
object CategoryReorder {

    /**
     * @param groupIds 该组当前的完整 id 列表（按原相对顺序）
     * @param orderedIds 调用方给出的新顺序（可能只含部分 id）
     * @return 组内完整的新顺序
     */
    fun resolveFinalOrder(groupIds: List<Long>, orderedIds: List<Long>): List<Long> {
        if (groupIds.isEmpty()) return emptyList()
        val groupIdSet = groupIds.toSet()
        // 只接受属于本组的 id
        // distinct：同一个 id 传两次不能出现两次 —— 落库时是按位置编号 sortOrder，
        // 重复 id 会让同一条分类拿到两个 sortOrder，顺序就乱了。
        val known = orderedIds.filter { it in groupIdSet }.distinct()
        val knownSet = known.toSet()
        // 本轮没被拖到的分类按原相对顺序补到末尾
        val missing = groupIds.filter { it !in knownSet }
        return known + missing
    }
}
