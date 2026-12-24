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
 * - 应用只提供中文，res/values-en 已删除，localeConfig 只声明 zh；
 * - 构建脚本用 androidResources.localeFilters 固化资源语言；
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

    @Test
    fun defaultResourcesAreChinese() {
        val defaults = defaultStrings
        val chineseKeys = listOf(
            "screen_ok", "screen_cancel", "screen_done", "custom_save", "custom_restore",
            "setup_welcome_title", "library_all_apps", "folder_name", "widget_search",
            "main_open_settings", "backup_saved", "profile_personal",
            // 本轮从硬编码英文收进资源的界面文案
            "screen_dock_full_move_out", "screen_widget_pending", "screen_widget_generic",
            "screen_clock_widget_tap_to_replace", "widget_tap_to_place_hold_to_drag",
            "status_battery_percent", "status_battery_charging", "status_wifi_connected",
            "status_wifi_connected_signal", "status_cellular_signal",
            "appearance_invalid_coordinates", "main_shade_setup_message", "main_app_unavailable",
            "backup_profile_requires_mapping"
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
    fun englishResourceDirectoryIsRemoved() {
        val candidates = listOf(
            File("app/src/main/res/values-en"), File("src/main/res/values-en")
        ).filter { it.exists() }
        assertTrue("应用只提供中文，values-en 目录应当已删除：$candidates", candidates.isEmpty())
    }

    @Test
    fun everyDefaultStringIsChinese() {
        // 除纯占位符文案外，默认资源不允许再出现整段英文。
        val latin = Regex("[A-Za-z]{3,}")
        defaultStrings.forEach { (key, value) ->
            val hasChinese = value.any { it.code in 0x4E00..0x9FFF }
            if (!hasChinese) {
                assertFalse("$key 的默认文案没有中文内容：$value", latin.containsMatchIn(value))
            }
        }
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
    fun localeConfigDeclaresChineseOnly() {
        val localeConfig = locate("app/src/main/res/xml/locales_config.xml", "src/main/res/xml/locales_config.xml")
        val text = localeConfig.readText()
        assertTrue(text.contains("android:name=\"zh\""))
        assertFalse("应用只提供中文，localeConfig 不应再声明 en", text.contains("android:name=\"en\""))
    }

    @Test
    fun buildScriptUsesLocaleFilters() {
        val gradle = locate("app/build.gradle.kts", "build.gradle.kts").readText()
        assertTrue("构建脚本应使用 androidResources.localeFilters", gradle.contains("localeFilters"))
        assertTrue(gradle.contains("\"zh\""))
        assertFalse("旧的 resourceConfigurations 应已迁移到 localeFilters", gradle.contains("resourceConfigurations +="))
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
