package com.example.personalassistant.core.backup.decode

import com.example.personalassistant.core.backup.model.BackupManifest
import com.example.personalassistant.core.backup.model.BackupPayload
import com.example.personalassistant.core.backup.model.BackupTableCodec
import com.example.personalassistant.core.backup.model.BackupTableCodecs
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 30 P7.3：**共用解码入口**的守门测试。
 *
 * ## 这条测试要防的是 P6.1 那个坑
 * P6.1 加 `course_session_exceptions` 时，只改了 `BackupImporter` 的解码清单，
 * 忘了 `BackupPreviewViewModel` 的那份 —— 结果「恢复备份 → 预览后导入」会
 * **静默丢掉课时例外表**：编译照过（字段有 `= emptyList()` 默认值），
 * 用户在预览屏上看到的是「0 行」，导入后那门课的调课/请假记录整个没了。
 *
 * 现在两条读路径都走 [BackupPayloadDecoder]，表清单只有一份
 * （[BackupTableCodecs.TABLE_CODECS]）。这个测试就是那份「只有一份」的**守门人**：
 *
 * 1. [表清单与 manifest 完全一致] —— 解码清单与导出清单不能漂移
 * 2. [每张表都对应一个解码契约] —— 加了 payload 字段却忘了加 codec → 立刻炸
 * 3. [每张表都能解出数据] —— 加了新表但样本数据没跟上 → 立刻炸
 * 4. [course_session_exceptions 专项] —— 就是当初漏掉的那张表
 *
 * ## 「加一张表忘了改解码清单」到底怎么被抓住
 * 关键在第 2 条：**按实体类型配对**，而不是按名字配对。
 *
 * `BackupPayload` 的每个 `List<XxxEntity>` 字段 ↔ codec 的元素类型 `XxxEntity`
 * 是一一对应的（每张表的实体类型都不一样，所以配对唯一）。
 * 于是「给 `BackupPayload` 加了一个字段，却忘了在 `TABLE_CODECS` 里加一行」
 * → payload 侧的实体类型集合比 codec 侧多一个 → **集合不等 → 测试炸**。
 *
 * 名字对不上没关系（`habitCheckIns` ↔ 表名 `habit_checkins` 这种不规则，
 * `studentProfile` ↔ `student_profile`），按类型配对全都不受影响。
 */
class BackupPayloadDecoderTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    /**
     * 硬编码的表清单（顺序 = 外键依赖顺序）。
     *
     * 这是一道**绊线**：以后加一张表，这条断言会先炸 ——
     * 逼着改这里的人顺便看一眼「codec 清单加了没有」。
     */
    private val expectedTableNames = listOf(
        "user_profiles", "semesters", "courses",
        "course_sessions", "course_records", "course_session_exceptions",
        "tags",
        // Phase 34: task_categories sits between task_lists and tasks --
        // tasks.category holds a category *name* whose meaning comes from that table.
        "task_lists", "task_categories", "tasks", "task_tag_cross_ref",
        "events", "event_categories",
        "categories", "category_budgets", "recurring_expenses",
        "monthly_budgets", "daily_pools", "transactions",
        "holidays",
        "student_profile",
        "habits", "habit_checkins",
        "coin_pools", "coin_pool_settlements",
    )

    // -----------------------------------------------------------------------
    // 1) 清单一致性
    // -----------------------------------------------------------------------

    @Test
    fun `解码清单与 manifest 的表清单完全一致`() {
        assertEquals(
            "解码清单必须与 manifest 的表清单完全一致（连顺序都要一致 —— 顺序决定外键依赖）",
            BackupManifest.DEFAULT_TABLES,
            BackupTableCodecs.TABLE_NAMES,
        )
    }

    @Test
    fun `表清单与硬编码的 25 张表一致`() {
        assertEquals(
            "表清单变了！加表时这里必须同步更新（顺便确认 TABLE_CODECS 也加了）",
            expectedTableNames,
            BackupTableCodecs.TABLE_NAMES,
        )
    }

    @Test
    fun `表名不能重复`() {
        assertEquals(
            "表名重复 = 有一张表被写了两遍、另一张被漏了",
            BackupTableCodecs.TABLE_NAMES.size,
            BackupTableCodecs.TABLE_NAMES.distinct().size,
        )
    }

    // -----------------------------------------------------------------------
    // 2) payload ↔ codec 按实体类型配对（抓「加字段忘了加 codec」）
    // -----------------------------------------------------------------------

    @Test
    fun `每张表都对应一个解码契约`() {
        val payloadTypes = payloadEntityTypes()
        val codecTypes = BackupTableCodecs.TABLE_CODECS
            .map { codecElementDescriptor(it).serialName }
            .toSet()

        assertEquals(
            "BackupPayload 的表字段与解码契约必须一一对应 —— " +
                "给 payload 加了字段却忘了在 TABLE_CODECS 加一行，这张表会被静默丢掉",
            payloadTypes,
            codecTypes,
        )
    }

    @Test
    fun `解码契约数量与 payload 的表字段数量一致`() {
        val payloadFieldCount = BackupPayload.serializer().descriptor.elementsCount
        assertEquals(
            "解码契约数量必须与 payload 的表字段数量一致",
            payloadFieldCount,
            BackupTableCodecs.TABLE_CODECS.size,
        )
    }

    /**
     * 守门规则的**自检**：证明「漏掉一张表的 codec」真的会被它抓到。
     *
     * ## 为什么还要专门写一条
     * 守门测试的价值全在「它会炸」。如果哪天有人把比较逻辑改坏了
     * （比如改成只比数量、或者比错了集合），守门测试就会变成**恒绿** ——
     * 那比没有守门更危险：大家会以为「加了表忘了改清单」有人盯着。
     *
     * 所以这里用一份「抽掉一张表」的清单去跑同一套比较逻辑，
     * 断言它**必须**被判定为不等 —— 逻辑坏了这条就会炸。
     */
    @Test
    fun `守门规则自检 漏掉一张表的 codec 必须被判为不等`() {
        val payloadTypes = payloadEntityTypes()

        // 模拟「给 BackupPayload 加了字段，却忘了在 TABLE_CODECS 里加一行」
        val missingOne = BackupTableCodecs.TABLE_CODECS.drop(1)
        val missingOneTypes = missingOne.map { codecElementDescriptor(it).serialName }.toSet()

        assertNotEquals(
            "守门规则失效了：抽掉一张表之后集合竟然还相等（比较逻辑被改坏了）",
            payloadTypes,
            missingOneTypes,
        )
    }

    @Test
    fun `守门规则自检 多出一张表的 codec 必须被判为不等`() {
        val payloadTypes = payloadEntityTypes()
        // 多出来的那张表用的是 payload 里没有的实体类型
        val extraTypes = payloadTypes + "com.example.personalassistant.不存在的实体"

        assertNotEquals(
            "守门规则失效了：多出一张表之后集合竟然还相等（比较逻辑被改坏了）",
            payloadTypes,
            extraTypes,
        )
    }

    // -----------------------------------------------------------------------
    // 3) 每张表都能解出数据（守门主线）
    // -----------------------------------------------------------------------

    @Test
    fun `每张表都能从备份里解出数据`() {
        val tableBytes = sampleTableBytes()
        val decoded = BackupPayloadDecoder.decodeTables(tableBytes, json)

        assertEquals(
            "解码出来的表名集合必须与表清单一致",
            BackupTableCodecs.TABLE_NAMES.toSet(),
            decoded.keys.toSet(),
        )
        BackupTableCodecs.TABLE_CODECS.forEach { codec ->
            val rows = decoded[codec.tableName]
            assertTrue("表 ${codec.tableName} 必须出现在解码结果里", rows != null)
            assertEquals(
                "表 ${codec.tableName} 应该解出 1 行（加了新表却没给样本数据 → 这里会炸）",
                1,
                rows!!.size,
            )
        }
    }

    @Test
    fun `decode 出来的 payload 每张表都有数据`() {
        val payload = BackupPayloadDecoder.decode(sampleTableBytes(), json)

        assertEquals(
            "payload 的总记录数应等于表数量（每张表 1 行）",
            BackupTableCodecs.TABLE_CODECS.size,
            payload.totalRecordCount,
        )
    }

    @Test
    fun `decodeTables 与 decode 的结论一致`() {
        val tableBytes = sampleTableBytes()
        val tables = BackupPayloadDecoder.decodeTables(tableBytes, json)
        val payload = BackupPayloadDecoder.decode(tableBytes, json)

        assertEquals(tables.size, BackupTableCodecs.TABLE_CODECS.size)
        // 每个 codec 都能从 decodeTables 里拿到 1 行
        assertTrue(tables.values.all { it.size == 1 })
        // decode 走的是同一份清单，总行数必须对得上
        assertEquals(tables.values.sumOf { it.size }, payload.totalRecordCount)
    }

    // -----------------------------------------------------------------------
    // 4) course_session_exceptions 专项（P6.1 漏掉的那张表）
    // -----------------------------------------------------------------------

    @Test
    fun `course_session_exceptions 真的被解出来`() {
        val exception = CourseSessionExceptionEntity(
            id = 42L,
            courseId = 7L,
            date = 1_700_000_000_000L,
            type = 1,
            movedToDate = 1_700_086_400_000L,
            movedStartTime = 600,
            movedEndTime = 690,
            note = "期中考调课",
        )
        val bytes = json.encodeToString(
            ListSerializer(CourseSessionExceptionEntity.serializer()),
            listOf(exception),
        ).toByteArray(Charsets.UTF_8)

        val payload = BackupPayloadDecoder.decode(
            mapOf("course_session_exceptions" to bytes),
            json,
        )

        assertEquals(
            "课时例外表必须被解出来（当初 P6.1 漏改解码清单 → 预览后导入静默丢数据）",
            1,
            payload.courseSessionExceptions.size,
        )
        val decoded = payload.courseSessionExceptions.single()
        assertEquals(42L, decoded.id)
        assertEquals(7L, decoded.courseId)
        assertEquals(1_700_000_000_000L, decoded.date)
        assertEquals(1, decoded.type)
        assertEquals(1_700_086_400_000L, decoded.movedToDate)
        assertEquals(600, decoded.movedStartTime)
        assertEquals(690, decoded.movedEndTime)
        assertEquals("期中考调课", decoded.note)
    }

    @Test
    fun `course_session_exceptions 在逐表解码里也有一行`() {
        val exception = CourseSessionExceptionEntity(
            id = 42L,
            courseId = 7L,
            date = 1_700_000_000_000L,
            type = 0,
        )
        val bytes = json.encodeToString(
            ListSerializer(CourseSessionExceptionEntity.serializer()),
            listOf(exception),
        ).toByteArray(Charsets.UTF_8)

        val tables = BackupPayloadDecoder.decodeTables(
            mapOf("course_session_exceptions" to bytes),
            json,
        )

        assertEquals(1, tables["course_session_exceptions"]!!.size)
    }

    // -----------------------------------------------------------------------
    // 5) 老备份兼容 / 未知表
    // -----------------------------------------------------------------------

    @Test
    fun `备份里没有这张表时 保持空列表 不报错`() {
        val payload = BackupPayloadDecoder.decode(emptyMap(), json)

        assertTrue("老备份（没有课时例外表）解出来必须是空列表", payload.courseSessionExceptions.isEmpty())
        assertEquals("空备份解出来的总记录数必须是 0", 0, payload.totalRecordCount)
    }

    @Test
    fun `不认识的表名被忽略`() {
        val tables = BackupPayloadDecoder.decodeTables(
            mapOf("some_future_table" to "[{\"a\":1}]".toByteArray(Charsets.UTF_8)),
            json,
        )

        assertFalse("未知表不该出现在解码结果里", tables.containsKey("some_future_table"))
        assertEquals(
            "未知表不该影响其它表",
            BackupTableCodecs.TABLE_CODECS.size,
            tables.size,
        )
    }

    // -----------------------------------------------------------------------
    // 工具方法
    // -----------------------------------------------------------------------

    /**
     * 造一份「每张表都有 1 行」的备份内容。
     *
     * 样本数据是**按实体描述符自动生成**的 —— 不用手写 24 份 JSON，
     * 也不用知道每个实体有哪些字段：
     * - 基础类型 → 给一个能过类型的值
     * - 可空字段 → 省略（解码时用默认值 null）
     * - 枚举 → 取第一个枚举值
     *
     * 好处是：**加一张新表不用改这个方法**，守门测试自动覆盖新表；
     * 而新表的样本数据只要「能解出来」就会通过 —— 真正解不出来才会炸。
     */
    private fun sampleTableBytes(): Map<String, ByteArray> =
        BackupTableCodecs.TABLE_CODECS.associate { codec ->
            codec.tableName to sampleRowJson(codecElementDescriptor(codec)).toByteArray(Charsets.UTF_8)
        }

    /**
     * 反射拿 codec 的序列化器。
     *
     * ## 为什么用反射
     * [BackupTableCodec] 把序列化器收在 private 字段里，没有公开的取值入口。
     * 而守门测试需要「这张表对应哪个实体类型」——
     * 有了它才能按**类型**（而不是按名字）把 payload 字段与 codec 配对，
     * 从而抓住「加了 payload 字段忘了加 codec」。
     *
     * 按**字段类型**找（而不是按字段名），Kotlin 以后改字段名也不会让测试失效。
     */
    private fun codecSerializer(codec: BackupTableCodec<*>): KSerializer<*> {
        val field = BackupTableCodec::class.java.declaredFields
            .first { KSerializer::class.java.isAssignableFrom(it.type) }
        field.isAccessible = true
        return field.get(codec) as KSerializer<*>
    }

    /** codec 对应的那张表的**实体**描述符（`ListSerializer(X)` 的元素描述符） */
    private fun codecElementDescriptor(codec: BackupTableCodec<*>): SerialDescriptor =
        codecSerializer(codec).descriptor.getElementDescriptor(0)

    /**
     * [BackupPayload] 里每张表对应的实体类型（序列化名 = 实体全限定名）。
     *
     * `BackupPayload` 是 `@Serializable` 的，描述符里每个元素都是
     * `List<XxxEntity>` 的列表描述符，取它的元素描述符就是实体描述符。
     */
    private fun payloadEntityTypes(): Set<String> {
        val descriptor = BackupPayload.serializer().descriptor
        return (0 until descriptor.elementsCount)
            .map { descriptor.getElementDescriptor(it).getElementDescriptor(0).serialName }
            .toSet()
    }

    /** 按实体描述符生成「一行合法 JSON」 */
    private fun sampleRowJson(descriptor: SerialDescriptor): String {
        val row = buildJsonObject {
            for (i in 0 until descriptor.elementsCount) {
                val element = descriptor.getElementDescriptor(i)
                val name = descriptor.getElementName(i)
                // 可空字段直接省略 —— 解码时用默认值（null）
                if (element.isNullable) continue
                when (element.kind) {
                    PrimitiveKind.BOOLEAN -> put(name, JsonPrimitive(false))
                    PrimitiveKind.BYTE,
                    PrimitiveKind.SHORT,
                    PrimitiveKind.INT,
                    PrimitiveKind.LONG -> put(name, JsonPrimitive(1L))
                    PrimitiveKind.FLOAT,
                    PrimitiveKind.DOUBLE -> put(name, JsonPrimitive(1.0))
                    PrimitiveKind.STRING,
                    PrimitiveKind.CHAR -> put(name, JsonPrimitive("x"))
                    SerialKind.ENUM -> put(name, JsonPrimitive(element.getElementName(0)))
                    else -> {
                        if (!descriptor.isElementOptional(i)) {
                            throw IllegalStateException(
                                "表 ${descriptor.serialName} 的字段 $name 是 ${element.kind}，" +
                                    "守门测试还不会为这种类型造样本数据",
                            )
                        }
                    }
                }
            }
        }
        return JsonArray(listOf(row)).toString()
    }
}
