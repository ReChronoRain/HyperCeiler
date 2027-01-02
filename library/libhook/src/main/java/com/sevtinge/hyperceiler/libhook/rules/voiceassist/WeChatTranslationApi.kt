// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** 同一版翻译界面的四个手动操作回调。 */
internal class TranslationActions(
    val menu: String,
    val bottomClick: String,
    val sideClick: String,
    val retry: String
)

// 每行只对应一个核实过的安装包，不跨版本拼接回调。
internal enum class WeChatTranslationApi(
    private val code: Long,
    private val version: String,
    val language: String,
    val actions: TranslationActions,
    val packageCheck: String,
    private val packageSet: String
) {
    V82(508002100L, "8.2.100.12415", "zq1.h",
        TranslationActions("n0", "onTransBtnClick", "onSideTransBtnClick", "onRetryBtnClick"), "B0", "O1"),
    V84(508004031L, "8.4.31.1515", "zs0.f", TranslationActions("j1", "c", "b", "e"), "y1", "V");

    fun accepts(versionCode: Long, versionName: String?): Boolean =
        versionCode == code && versionName == version

    // 任一参数、返回类型或只读集合声明变化时，整组不注册。
    fun verify(service: Class<*>, bottom: Class<*>, side: Class<*>, languageType: Class<*>): Field? = runCatching {
        require(languageType.name == language)
        val bool = Boolean::class.javaPrimitiveType!!
        service.getDeclaredMethod(packageCheck).also {
            require(it.returnType == bool && !Modifier.isStatic(it.modifiers))
        }
        service.getDeclaredMethod(actions.menu, service, languageType).also {
            require(it.returnType == Void.TYPE && Modifier.isStatic(it.modifiers))
        }
        fun event(type: Class<*>, name: String, vararg signature: Class<*>) {
            val method = type.getDeclaredMethod(name, *signature)
            require(method.returnType == Void.TYPE && !Modifier.isStatic(method.modifiers))
        }
        event(bottom, actions.bottomClick, bool)
        event(side, actions.sideClick, bool)
        event(bottom, actions.retry)
        service.getDeclaredField(packageSet).also {
            require(it.type == Set::class.java && Modifier.isPublic(it.modifiers) &&
                Modifier.isStatic(it.modifiers) && Modifier.isFinal(it.modifiers))
        }
    }.getOrNull()
}
