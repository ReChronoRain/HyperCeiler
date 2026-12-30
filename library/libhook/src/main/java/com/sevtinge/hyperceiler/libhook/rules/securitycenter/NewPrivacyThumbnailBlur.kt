package com.sevtinge.hyperceiler.libhook.rules.securitycenter

import android.content.Context
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.json.JSONObject
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/**
 * Blocks automatic updates to recents privacy thumbnail blur settings outside the settings UI.
 */
object NewPrivacyThumbnailBlur : BaseHook() {
    private const val BLUR_SETTINGS_KEY = "miui_recents_privacy_thumbnail_blur"
    private const val SETTINGS_CLASS_NAME = "PrivacyThumbnailBlurSettings"

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        singleBlurUpdates
        batchBlurUpdates
        extraBlurUpdates
        return true
    }

    private val singleBlurUpdates by lazy<List<Method>> {
        requiredMemberList("newPtb") {
            it.findClass {
                matcher {
                    addUsingString(BLUR_SETTINGS_KEY, StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    paramTypes(Context::class.java, String::class.java, Boolean::class.java)
                }
            }
        }
    }

    private val batchBlurUpdates by lazy<List<Method>> {
        optionalMemberList("newPtbBatch") {
            it.findClass {
                matcher {
                    addUsingString(BLUR_SETTINGS_KEY, StringMatchType.Contains)
                }
            }.findMethod {
                matcher {
                    paramTypes(Context::class.java, Boolean::class.java, List::class.java)
                }
            }
        }
    }

    private val extraBlurUpdates by lazy<List<Method>> {
        optionalMemberList("newPtbExtra") {
            val blurClass = it.findClass {
                matcher {
                    addUsingString(BLUR_SETTINGS_KEY, StringMatchType.Contains)
                }
            }
            blurClass.findMethod {
                matcher {
                    paramTypes(Context::class.java, ArrayList::class.java)
                }
            }.apply {
                addAll(
                    blurClass.findMethod {
                        matcher {
                            paramTypes(Context::class.java, JSONObject::class.java)
                        }
                    }
                )
            }
        }
    }

    private fun isCalledFromBlurSettings(): Boolean {
        return Thread.currentThread().stackTrace.any {
            it.className.contains(SETTINGS_CLASS_NAME)
        }
    }

    private fun blockOutsideSettings(methods: List<Method>) {
        methods.forEach { method ->
            method.createBeforeHook { param ->
                if (!isCalledFromBlurSettings()) {
                    param.result = null
                }
            }
        }
    }

    override fun init() {
        blockOutsideSettings(singleBlurUpdates)
        blockOutsideSettings(batchBlurUpdates)
        blockOutsideSettings(extraBlurUpdates)
    }
}
