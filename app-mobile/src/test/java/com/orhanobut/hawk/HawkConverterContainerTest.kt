package com.orhanobut.hawk

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Type

/**
 * R14 的回归门禁：Hawk 对「容器类型」的读写自洽。
 *
 * 背景：`core/build.gradle` 曾把 gson 从 2.10.1 抬到 2.15.0（B11-A），而 Hawk 2.0.1 的
 * `HawkConverter.toList/toSet/toMap` 全是 `new TypeToken<List<T>>() {}` 这种**未绑定泛型**
 * 的写法。Gson ≥ 2.11 对匿名 TypeToken 加严校验，遇到类型变量直接抛
 * `JsonIOException: TypeToken type argument must not contain a type variable`，
 * 而这个异常被 Hawk 的 facade 吞掉、回落默认值 —— 表现是「接口配置新增不落库、列表变空」，
 * 单元测试与编译全都正常，只有真机上用户可见。
 *
 * 所以这里不去测 Hawk 的 SharedPreferences 层（那需要 Context），而是直接把内部
 * `HawkConverter` 拉出来，用纯 Gson 的 Parser 跑一遍容器读写的往返。它跑在 JVM 上、
 * 不依赖 Robolectric，进 `:app-mobile:testUniversalDebugUnitTest` 就生效：
 * **谁再把 gson 抬到 2.11+，这个用例会红。**
 *
 * 注意：`HawkConverter` / `DataInfo` 是包级私有，本文件必须待在这个包里才能访问，
 * 不要把它挪到自己的包下。
 */
class HawkConverterContainerTest {

    /** 只依赖 gson 的 Parser：[GsonParser] 用了 android.text.TextUtils，纯 JVM 下不可用。 */
    private class PlainGsonParser(private val gson: Gson = Gson()) : Parser {
        override fun <T> fromJson(content: String?, type: Type?): T? {
            if (content.isNullOrEmpty() || type == null) return null
            @Suppress("UNCHECKED_CAST")
            return gson.fromJson(content, type) as T
        }

        override fun toJson(body: Any?): String = gson.toJson(body)
    }

    private data class ProbeItem(val id: Long, val name: String, val weight: Double)

    private val converter = HawkConverter(PlainGsonParser())

    @Test
    fun `列表读回条数一致且元素类型还原`() {
        val source = ArrayList<ProbeItem>().apply {
            add(ProbeItem(1L, "第一组", 0.5))
            add(ProbeItem(2L, "第二组", 1.25))
            add(ProbeItem(3L, "第三组", 2.0))
        }
        val json = converter.toString(source)
        val info = DataInfo(DataInfo.TYPE_LIST, json, ProbeItem::class.java, null)

        @Suppress("UNCHECKED_CAST")
        val restored = converter.fromString<List<ProbeItem>>(json, info)

        assertEquals("列表条数不一致（集合类 Hawk 写入后读回为空就是 R14 的形态）", 3, restored.size)
        assertEquals(source, restored)
        assertTrue("元素没有被还原成声明类型", restored[0] is ProbeItem)
    }

    @Test
    fun `字符串列表往返不丢项`() {
        val source = arrayListOf("v1037ok", "CatV3cms", "CatV3")
        val json = converter.toString(source)
        val info = DataInfo(DataInfo.TYPE_LIST, json, String::class.java, null)

        @Suppress("UNCHECKED_CAST")
        val restored = converter.fromString<List<String>>(json, info)

        assertEquals(source, restored)
    }

    @Test
    fun `集合往返不丢项`() {
        val json = converter.toString(setOf("a", "b", "c"))
        val info = DataInfo(DataInfo.TYPE_SET, json, String::class.java, null)

        @Suppress("UNCHECKED_CAST")
        val restored = converter.fromString<Set<String>>(json, info)

        assertEquals(setOf("a", "b", "c"), restored)
    }

    @Test
    fun `映射往返键值都还原成声明类型`() {
        val source = linkedMapOf("cat" to 11, "novel" to 7)
        val json = converter.toString(source)
        val info = DataInfo(DataInfo.TYPE_MAP, json, String::class.java, Int::class.javaObjectType)

        @Suppress("UNCHECKED_CAST")
        val restored = converter.fromString<Map<String, Int>>(json, info)

        assertEquals(source, restored)
    }

    @Test
    fun `对象往返字段完整`() {
        val source = ProbeItem(9L, "对象", 3.5)
        val json = converter.toString(source)
        val info = DataInfo(DataInfo.TYPE_OBJECT, json, ProbeItem::class.java, null)

        val restored = converter.fromString<ProbeItem>(json, info)

        assertEquals(source, restored)
    }
}
