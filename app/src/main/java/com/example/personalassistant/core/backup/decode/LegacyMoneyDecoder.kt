package com.example.personalassistant.core.backup.decode

import com.example.personalassistant.core.money.yuanToCents
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Phase 31 3.3：**老备份**（金额用「元」、键名不带 `Cents`）的金额兼容解码层。
 *
 * ## 为什么需要它
 *
 * Phase 31 3.3 把记账金额从 `Double`（元）改成 `Long`（分），
 * 备份里的金额**键名**也跟着改了（`amount` → `amountCents`）——
 * 因为同一个键名没法区分「12.34 元」与「12 分」，
 * 沿用旧键会把 12.34 元读成 12 分（差 100 倍，比丢失更难被用户察觉）。
 *
 * 但老备份**不能就这么丢掉**：用户的余额、预算、零钱池、流水都在里面。
 * 缺了兼容层，老备份导入后是**静默错账**：
 *
 * - `BackupModule` 的 Json 开了 `ignoreUnknownKeys = true`
 *   → 老键 `amount` 被当成未知键跳过；
 * - 新键 `amountCents` 缺失 → 落属性默认值 `0L`；
 * - 9 张表 14 列金额**全部归零**，不报错、不崩溃。
 *
 * 用户看到的现象是「恢复完备份，账上没钱了」——
 * 而且**没有任何提示**告诉他「你的钱被清零了」。
 *
 * ## 怎么修
 *
 * 不新建一套「老格式 Entity」数据类（9 张表 × 二十来列 = 维护两套 schema，
 * 迟早会漂），而是**在解码之前把老 JSON 就地改写成新格式**：
 *
 * ```
 * {"amount": 25.5}   →   {"amountCents": 2550}
 * ```
 *
 * 改写完还是原来那套 Entity / 序列化器，后面的解码逻辑一个字都不用改。
 *
 * ## 判据：为什么按「键名探测」而不是只按版本号
 *
 * 主判据是 [com.example.personalassistant.core.backup.model.BackupManifest.formatVersion]：
 * `≤ 7` 的备份一定是老格式（v8 才是「分」）。
 *
 * 但**实际改写靠的是键名探测**，而不是版本号 ——
 * 因为「表里出现了老键名、且没有新键名」这件事本身就是老格式的**定义**，
 * 而它对新备份是**恒等**的（新备份里根本没有老键名，一个字节都不会被改）。
 *
 * 这样还有一个额外好处：**拿不到 manifest 的那条读路径也能救回来** ——
 * 「预览后导入」（`BackupPreviewViewModel`）不在本次改造范围内，
 * 它调解码器时不带版本号；靠键名探测，它照样能把老备份的金额还原。
 *
 * ## ⚠️ 为什么「读不出来就报错」不是答案
 *
 * 老备份是**用户仅剩的副本**。因为键名对不上就拒绝导入，
 * 等于告诉用户「你的备份坏了，救不回来了」——
 * 而它其实**完全可救**，只是键名换了、单位换了。
 * 所以这里的选择永远是「尽力还原」，不是「一报错了事」。
 */
object LegacyMoneyDecoder {

    /**
     * 最后一份「金额用元、键名不带 `Cents`」的备份格式版本。
     *
     * v8（Phase 31 3.3）起金额键名改成 `xxxCents`、单位改成「分」。
     */
    const val LAST_LEGACY_MONEY_FORMAT_VERSION: Int = 7

    /**
     * 表名 → 该表的「老键名 → 新键名」清单。
     *
     * ⚠️ **按表列，不按键名全局列** —— 因为键名脱离表就没有意义：
     * 将来若有哪张表有个**不是金额**的 `amount` 字段，
     * 全局映射会把它也乘 100；按表列则不会误伤。
     *
     * 覆盖 9 张表 / 14 个金额列（与 `Migration_27_28` 重建的那 9 张表一致）。
     */
    private val MONEY_KEYS: Map<String, List<Pair<String, String>>> = mapOf(
        "transactions" to listOf("amount" to "amountCents"),
        "tasks" to listOf("amount" to "amountCents"),
        "category_budgets" to listOf("amount" to "amountCents"),
        "recurring_expenses" to listOf("amount" to "amountCents"),
        "coin_pool_settlements" to listOf("amount" to "amountCents"),
        "coin_pools" to listOf("balance" to "balanceCents"),
        "user_profiles" to listOf("initialBalance" to "initialBalanceCents"),
        "monthly_budgets" to listOf(
            "totalAmount" to "totalAmountCents",
            "warningThreshold" to "warningThresholdCents",
        ),
        "daily_pools" to listOf(
            "dailyBudget" to "dailyBudgetCents",
            "remainingAmount" to "remainingAmountCents",
            "totalSpentToday" to "totalSpentTodayCents",
            "totalIncomeToday" to "totalIncomeTodayCents",
            "carryOver" to "carryOverCents",
        ),
    )

    /**
     * 这份备份是不是「金额用元」的老格式？
     *
     * @param formatVersion manifest 里的备份格式版本；`null` = 拿不到（预览路径）
     */
    fun isLegacyFormat(formatVersion: Int?): Boolean =
        formatVersion == null || formatVersion <= LAST_LEGACY_MONEY_FORMAT_VERSION

    /**
     * 把老备份的表 JSON 改写成新格式（老键名 + 元 → 新键名 + 分）。
     *
     * **幂等**：对老备份最多改一次；对新格式是恒等操作（一个字节都不改）。
     *
     * @param tableBytes 表名 → 该表 JSON 的字节
     * @param json 反序列化用的 Json（与生产 DI 注入的同一个实例）
     * @param formatVersion 备份格式版本（`null` = 拿不到，例如预览路径）
     * @return 改写后的表字节（原样返回没被改的表）
     */
    fun rewrite(
        tableBytes: Map<String, ByteArray>,
        json: Json,
        formatVersion: Int? = null,
    ): Map<String, ByteArray> {
        if (tableBytes.isEmpty()) return tableBytes

        // formatVersion 是**主判据**：
        // - `≤ 7` → 一定是老格式（v8 才是「分」）→ 必须改写，老备份的金额靠这一步救回来；
        // - `≥ 8` → 一定是新格式 → 里面**根本没有老键名** → 改写必然是恒等的，直接跳过
        //   （省掉 24 次 JSON 解析；顺带保证新备份的字节一个都不动）；
        // - `null` → 拿不到版本号（「预览后导入」那条路径不传）→ 只能靠键名探测。
        //
        // ⚠️ 「版本号说 8、内容却是老键名」的备份（手工改过的）会被跳过去 ——
        // 但那种备份**过不了 checksum 校验**（校验的是 ZIP 里原始条目的 sha256），
        // 所以它根本走不到解码这一步。
        if (formatVersion != null && formatVersion > LAST_LEGACY_MONEY_FORMAT_VERSION) {
            return tableBytes
        }

        var changed = false
        val result = LinkedHashMap<String, ByteArray>(tableBytes.size)
        for ((tableName, bytes) in tableBytes) {
            val keys = MONEY_KEYS[tableName]
            val rewritten = if (keys == null) null else rewriteTable(bytes, keys, json)
            if (rewritten == null) {
                result[tableName] = bytes
            } else {
                result[tableName] = rewritten
                changed = true
            }
        }
        return if (changed) result else tableBytes
    }

    /**
     * 改写单张表；没有需要改的金额列时返回 null（表示「原样保留」）。
     */
    private fun rewriteTable(
        bytes: ByteArray,
        keys: List<Pair<String, String>>,
        json: Json,
    ): ByteArray? {
        val root = runCatching {
            json.parseToJsonElement(bytes.toString(Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (root !is JsonArray) return null

        var touched = false
        val rows = root.map { row ->
            if (row !is JsonObject) return@map row
            // ⚠️ 必须显式声明为 JsonObject：
            // 变量被重新赋值后 smart cast 会失效，类型退回 JsonElement →
            // `containsKey` / `toMutableMap` / `obj[key]` 全都找不到。
            var obj: JsonObject = row
            for ((legacyKey, centsKey) in keys) {
                // 老键不在 → 这张表本来就是新格式（或本来就没这个金额）
                if (!obj.containsKey(legacyKey)) continue
                // 新键已经在 → 以新键为准，不动（防呆：混合格式的备份也能读）
                if (obj.containsKey(centsKey)) continue
                val cents = toCents(obj[legacyKey]) ?: continue
                val map = obj.toMutableMap()
                map.remove(legacyKey)
                map[centsKey] = JsonPrimitive(cents)
                obj = JsonObject(map)
                touched = true
            }
            obj
        }
        if (!touched) return null
        return json.encodeToString(JsonElement.serializer(), JsonArray(rows))
            .toByteArray(Charsets.UTF_8)
    }

    /**
     * 老 JSON 里的金额值（元）→ 分。
     *
     * 返回 null = 「这个值不该换算」，原样保留：
     * - 不是数字（字符串 / null / 对象）—— 不猜；
     * - 不是有限数（NaN / Infinity）—— 那是坏数据，不该被换算成一个假的金额；
     *   留着它，交给后面的解码器按原本的方式报错。
     */
    private fun toCents(element: JsonElement?): Long? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString) return null
        val yuan = primitive.doubleOrNull ?: return null
        if (!yuan.isFinite()) return null
        return yuanToCents(yuan)
    }
}
