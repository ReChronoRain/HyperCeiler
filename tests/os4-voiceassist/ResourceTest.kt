// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
private const val WECHAT_TITLE = "voiceassist_wechat_screen_translation"
private const val FORCE_TITLE = "aiasst_force_translation"
private const val FORCE_SUMMARY = "${FORCE_TITLE}_desc"
private const val WECHAT_KEY = "prefs_key_$WECHAT_TITLE"
private const val ALL_APPS_KEY = "prefs_key_voiceassist_unlock_screen_trans_blacklist"
private const val SIMPLIFIED_CHINESE = "values-zh-rCN"

private fun readElements(path: String, tag: String): List<Element> {
    val factory = DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    factory.isXIncludeAware = false
    factory.isExpandEntityReferences = false
    val document = factory.newDocumentBuilder().parse(File("../../library/core/src/main/res", path))
    val elements = document.getElementsByTagNameNS(null, tag)
    return List(elements.length) { elements.item(it) as Element }
}

private fun Element.android(name: String): String = getAttributeNS(ANDROID_NS, name)

private fun List<Element>.disabledSwitch(key: String): Element {
    val entry = single { it.android("key") == key }
    check(entry.android("defaultValue") == "false") { "$key 应默认关闭" }
    return entry
}

/** 两个设置页共用微信开关，分屏限制和全应用选项保持独立。 */
internal fun checkTranslationResources() {
    val voice = readElements("xml/voiceassist.xml", "SwitchPreference")
    voice.disabledSwitch(WECHAT_KEY)
    voice.disabledSwitch(ALL_APPS_KEY)
    val vision = readElements("xml/aiasst.xml", "SwitchPreference")
    val force = vision.disabledSwitch(WECHAT_KEY)
    check(!force.hasAttributeNS(ANDROID_NS, "dependency"))
    check(vision.none { it.android("key") == ALL_APPS_KEY })
    check(force.android("title") == "@string/$FORCE_TITLE")
    check(force.android("summary") == "@string/$FORCE_SUMMARY")

    val names = listOf(WECHAT_TITLE, "${WECHAT_TITLE}_desc", FORCE_TITLE, FORCE_SUMMARY)
    for (locale in listOf("values", SIMPLIFIED_CHINESE, "values-zh-rTW", "values-zh-rHK")) {
        val entries = readElements("$locale/strings_voiceassist.xml", "string")
            .filter { it.parentNode == it.ownerDocument.documentElement }
        val strings = names.associateWith { name ->
            entries.single { it.getAttribute("name") == name }.textContent
        }
        check(strings.values.all { it.isNotBlank() }) { "$locale 的翻译文案为空" }
        if (locale == SIMPLIFIED_CHINESE) {
            check(strings[FORCE_TITLE] == "强制翻译")
            check(strings[FORCE_SUMMARY] == "解除对部分软件翻译限制，如微信等。")
        }
    }
}
