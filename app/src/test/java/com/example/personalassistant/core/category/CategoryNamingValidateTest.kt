package com.example.personalassistant.core.category

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Phase 32 C4：UI 层本地校验（[CategoryNaming.validateName]）的用例。
 *
 * ## 为什么 UI 层要有一份
 *
 * 领域层的 [CategoryNaming.requireUniqueName] 是**最后一道防线**（提交之后才发现）。
 * UI 层要的是「边输边提示」，所以另有一份返回文案、不抛异常的 [validateName]。
 *
 * 关键不变式：**UI 放行的名字，领域层一定收得下** —— 两份规则必须一致，
 * 否则用户会遇到「界面说没问题、点保存却说不行」。
 */
class CategoryNamingValidateTest {

    @Test
    fun `blank name is rejected`() {
        assertEquals("分类名不能为空", CategoryNaming.validateName("   ", emptySet()))
        assertEquals("分类名不能为空", CategoryNaming.validateName("", emptySet()))
    }

    @Test
    fun `fresh name passes`() {
        assertNull(CategoryNaming.validateName("餐饮", emptySet()))
    }

    @Test
    fun `name is trimmed before comparison`() {
        // 输入带首尾空白 → 跟库里那个「餐饮」撞了
        assertEquals(
            "已存在同名分类：餐饮",
            CategoryNaming.validateName("  餐饮  ", setOf("餐饮")),
        )
        // 库里那个带空白、输入是干净的 → 也算撞
        assertEquals(
            "已存在同名分类：餐饮",
            CategoryNaming.validateName("餐饮", setOf(" 餐饮 ")),
        )
    }

    @Test
    fun `duplicate name is rejected`() {
        assertEquals(
            "已存在同名分类：餐饮",
            CategoryNaming.validateName("餐饮", setOf("餐饮", "交通")),
        )
    }

    @Test
    fun `editing to its own name passes`() {
        assertNull(CategoryNaming.validateName("餐饮", setOf("餐饮"), selfName = "餐饮"))
    }

    @Test
    fun `editing to another existing name is rejected`() {
        assertEquals(
            "已存在同名分类：交通",
            CategoryNaming.validateName("交通", setOf("餐饮", "交通"), selfName = "餐饮"),
        )
    }

    @Test
    fun `the message matches the exception text`() {
        // UI 的红字与领域层抛出的异常文案必须一致 ——
        // 不一致的话，用户先看到「已存在同名分类：餐饮」，提交后却看到另一句话。
        val fromUi = CategoryNaming.validateName("餐饮", setOf("餐饮"))
        val fromDomain = DuplicateCategoryNameException("餐饮").message
        assertEquals(fromDomain, fromUi)
    }
}
