package com.example.personalassistant.core.category

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CategoryNaming] 的规则测试（Phase 32 C3）
 */
class CategoryNamingTest {

    @Test
    fun `blank name is rejected`() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            CategoryNaming.requireValidName("   ")
        }
        assertEquals("分类名不能为空", e.message)
    }

    @Test
    fun `name is trimmed`() {
        assertEquals("餐饮", CategoryNaming.requireValidName("  餐饮  "))
    }

    @Test
    fun `no existing category means no conflict`() {
        CategoryNaming.requireUniqueName("餐饮", existingId = null, selfId = 0L)
    }

    @Test
    fun `same category renaming to its own name is allowed`() {
        CategoryNaming.requireUniqueName("餐饮", existingId = 7L, selfId = 7L)
    }

    @Test
    fun `different category with the same name is rejected`() {
        val e = assertThrows(DuplicateCategoryNameException::class.java) {
            CategoryNaming.requireUniqueName("餐饮", existingId = 7L, selfId = 9L)
        }
        assertEquals("已存在同名分类：餐饮", e.message)
    }

    @Test
    fun `duplicate exception is an IllegalArgumentException`() {
        // 调用方既有代码 catch 的是 IllegalArgumentException —— 换子类不能破坏它们
        val e = assertThrows(IllegalArgumentException::class.java) {
            CategoryNaming.requireUniqueName("餐饮", existingId = 7L, selfId = 9L)
        }
        assertTrue(e is DuplicateCategoryNameException)
    }
}
