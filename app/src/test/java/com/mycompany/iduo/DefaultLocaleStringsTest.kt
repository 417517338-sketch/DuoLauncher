package com.mycompany.iduo

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * 证明「默认语言为简体中文」这一基线约定：
 * - 默认资源目录 res/values 中放的是中文文案；
 * - 英文文案只存在于 res/values-en；
 * - localeConfig / resourceConfigurations 已配置 zh 与 en；
 * - Discover（Google 信息流）默认关闭。
 */
class DefaultLocaleStringsTest {

    private fun locate(vararg candidates: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            for (candidate in candidates) {
                val file = File(dir, candidate)
                if (file.isFile) return file
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到资源文件：${candidates.joinToString()}")
    }

    private fun readStrings(path: File): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(path)
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val element = nodes.item(index) as Element
            element.getAttribute("name") to element.textContent
        }
    }

    private val defaultStrings: Map<String, String>
        get() = readStrings(locate("app/src/main/res/values/strings.xml", "src/main/res/values/strings.xml"))

    private val englishStrings: Map<String, String>
        get() = readStrings(locate("app/src/main/res/values-en/strings.xml", "src/main/res/values-en/strings.xml"))

    @Test
    fun defaultResourcesAreChinese() {
        val defaults = defaultStrings
        val chineseKeys = listOf(
            "screen_ok", "screen_cancel", "screen_done", "custom_save", "custom_restore",
            "setup_welcome_title", "library_all_apps", "folder_name", "widget_search",
            "main_open_settings", "backup_saved", "profile_personal"
        )
        chineseKeys.forEach { key ->
            val value = defaults[key]
            assertTrue("默认资源缺少 $key", value != null && value.isNotBlank())
            assertTrue("$key 的默认文案不是中文：$value", value!!.any { it.code in 0x4E00..0x9FFF })
        }
        assertEquals("确定", defaults["screen_ok"])
        assertEquals("取消", defaults["screen_cancel"])
    }

    @Test
    fun englishCopyLivesInValuesEnOnly() {
        val defaults = defaultStrings
        val english = englishStrings
        assertEquals("values 与 values-en 的键集合应一致", defaults.keys, english.keys)
        assertEquals("OK", english["screen_ok"])
        assertEquals("Cancel", english["screen_cancel"])
        assertTrue(defaults["screen_ok"] != english["screen_ok"])
        // 英文目录之外不应再有同名英文默认文案
        assertFalse(defaults.containsValue("OK"))
    }

    @Test
    fun noLeftoverPlaceholdersInChineseResources() {
        val defaults = defaultStrings
        defaults.forEach { (key, value) ->
            assertTrue("$key 文案为空", value.isNotBlank())
            assertFalse("$key 含有未替换的占位符：$value", value.contains("\${"))
            assertFalse("$key 含有未替换的 %s 占位符：$value", value.contains("%s"))
        }
    }

    @Test
    fun localeConfigDeclaresChineseAndEnglish() {
        val localeConfig = locate("app/src/main/res/xml/locales_config.xml", "src/main/res/xml/locales_config.xml")
        val text = localeConfig.readText()
        assertTrue(text.contains("android:name=\"zh\""))
        assertTrue(text.contains("android:name=\"en\""))

        val gradle = locate("app/build.gradle.kts", "build.gradle.kts").readText()
        assertTrue(gradle.contains("resourceConfigurations"))
        assertTrue(gradle.contains("\"zh\""))
        assertTrue(gradle.contains("\"en\""))
    }

    @Test
    fun discoverFeatureIsDisabledByDefault() {
        assertFalse("Discover 默认应为关闭状态", LauncherState().discoverEnabled)
    }

    @Test
    fun packageNameIsRebranded() {
        val gradle = locate("app/build.gradle.kts", "build.gradle.kts").readText()
        assertTrue(gradle.contains("namespace = \"com.mycompany.iduo\""))
        assertTrue(gradle.contains("applicationId = \"com.mycompany.iduo\""))
        assertFalse(gradle.contains("com.jake.duolauncher"))
    }
}
