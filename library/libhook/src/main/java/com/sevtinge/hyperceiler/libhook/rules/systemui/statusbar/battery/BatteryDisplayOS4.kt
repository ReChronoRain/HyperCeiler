// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.interceptHookMethod
import kotlin.math.roundToInt

/** MIUI lays out the two containers by field, independently of their XML order. */
internal object BatteryDisplayOS4 {
    private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }

    class TextStyle(
        val size: Float, val markSize: Float, val bold: Boolean, val hideMark: Boolean,
        val start: Int, val end: Int, val vertical: Int, val markVertical: Int
    )

    fun installText(owner: Class<*>, style: TextStyle, onFailure: (Throwable) -> Unit) {
        val digits = owner.field("mBatteryPercentView")
        val mark = owner.field("mBatteryPercentMarkView")
        // These two children are only displayed in external mode. Style them when
        // inflated even if the meter is initially in its inner or island layout.
        owner.getDeclaredMethod("updateAll").createAfterHook { param ->
            if (param.hasThrowable || param.isSkipped) return@createAfterHook
            val number = digits.get(param.thisObject) as? TextView ?: return@createAfterHook
            val symbol = mark.get(param.thisObject) as? TextView ?: return@createAfterHook
            val unit = number.resources.displayMetrics.density * 0.5f
            val right = (style.end * unit).roundToInt()
            if (style.size > 7.5f) number.setTextSize(TypedValue.COMPLEX_UNIT_DIP, style.size)
            if (style.bold) number.typeface = Typeface.DEFAULT_BOLD
            number.setPaddingRelative((style.start * unit).roundToInt(),
                ((style.vertical - 12) * unit).roundToInt(), if (style.hideMark) right else 0, number.paddingBottom)
            if (style.hideMark) return@createAfterHook
            if (style.markSize > 7.5f) symbol.setTextSize(TypedValue.COMPLEX_UNIT_DIP, style.markSize)
            // 27 is the default sentinel. updateAll has supplied the OEM padding
            // for this density, independent of the digit's own vertical offset.
            val top = if (style.markVertical == 27) symbol.paddingTop
                else ((style.markVertical - 13) * unit).roundToInt()
            symbol.setPaddingRelative(symbol.paddingStart, top, right, symbol.paddingBottom)
        }
        // The optimization listener reapplies the system typeface without updateAll.
        if (style.bold) runCatching {
            owner.getDeclaredMethod("onChanged", Boolean::class.java).createAfterHook { param ->
                if (param.hasThrowable || param.isSkipped) return@createAfterHook
                (digits.get(param.thisObject) as? TextView)?.typeface = Typeface.DEFAULT_BOLD
            }
        }.onFailure(onFailure)
    }

    fun installSwap(owner: Class<*>) {
        val icon = owner.field("mBatteryDigitalView")
        val percent = owner.field("mBatteryPercentContainer")
        val style = owner.field("mBatteryStyle")
        owner.getDeclaredMethod("onLayout", Boolean::class.java, Int::class.java, Int::class.java,
            Int::class.java, Int::class.java).createAfterHook { param ->
            if (param.hasThrowable || param.isSkipped) return@createAfterHook
            val meter = param.thisObject as? View ?: return@createAfterHook
            if (style.get(meter) != 3) return@createAfterHook
            val image = icon.get(meter) as? View ?: return@createAfterHook
            val text = percent.get(meter) as? View ?: return@createAfterHook
            if (image.parent !== meter || text.parent !== meter ||
                image.visibility != View.VISIBLE || text.visibility != View.VISIBLE ||
                image.width <= 0 || text.width <= 0) return@createAfterHook
            // Preserve the gap, padding, vertical bounds and any animation translations.
            val rtl = meter.layoutDirection == View.LAYOUT_DIRECTION_RTL
            if (if (rtl) text.right > image.left else image.right > text.left) return@createAfterHook
            val moveImage = if (rtl) text.left - image.left else text.right - image.right
            val moveText = if (rtl) image.right - text.right else image.left - text.left
            image.offsetLeftAndRight(moveImage)
            text.offsetLeftAndRight(moveText)
        }
    }

    fun installVisibility(
        owner: Class<*>, hideIcon: Boolean, hidePercent: Boolean, hideMark: Boolean,
        hideCharging: Boolean, onFailure: (Throwable) -> Unit
    ) {
        val fields = buildList {
            if (hideIcon) add("mBatteryDigitalView")
            if (hidePercent) add("mBatteryPercentContainer")
            else if (hideMark) add("mBatteryPercentMarkView")
            if (hideCharging) add("mBatteryChargingView")
        }.mapNotNull { name -> runCatching { owner.field(name) }.onFailure(onFailure).getOrNull() }

        fun applyHidden(meter: Any) {
            for (field in fields) {
                val view = field.get(meter) as? View ?: continue
                if (view.visibility != View.GONE) view.visibility = View.GONE
            }
        }

        // Both methods can independently show children after config, island and charging changes.
        for (method in listOf("onBatteryStyleChanged", "updateChargeAndText", "updateAll")) {
            runCatching {
                val target = if (method == "onBatteryStyleChanged") owner.getDeclaredMethod(method, Int::class.java)
                    else owner.getDeclaredMethod(method)
                target.createAfterHook {
                    if (!it.hasThrowable && !it.isSkipped) applyHidden(it.thisObject)
                }
            }.onFailure(onFailure)
        }

        if (hidePercent && !hideIcon) runCatching {
            // Style 1 draws numbers twice: a hollow cutout and the foreground glyph.
            val renderer = owner.field("mHollowBatteryIconView").type
            val foreground = renderer.field("textPaint")
            val cutout = renderer.field("hollowTextPaint")
            renderer.interceptHookMethod("onDraw", Canvas::class.java) { chain ->
                val text = foreground.get(chain.thisObject) as? Paint ?: return@interceptHookMethod chain.proceed()
                val hollow = cutout.get(chain.thisObject) as? Paint ?: return@interceptHookMethod chain.proceed()
                val textSize = text.textSize
                val hollowSize = hollow.textSize
                try {
                    text.textSize = 0f
                    hollow.textSize = 0f
                    chain.proceed()
                } finally {
                    text.textSize = textSize
                    hollow.textSize = hollowSize
                }
            }
        }.onFailure(onFailure)

        if (hideCharging && !hideIcon) runCatching {
            // Styles 0/3 bake the charging indicator into a drawable. Only select the
            // plain art while this child renders. Leave the battery controller untouched.
            val renderer = owner.field("mBatteryIconView").type
            val charging = renderer.field("mCharging")
            val quick = renderer.field("mQuickCharging")
            if (charging.type != Boolean::class.java || quick.type != Boolean::class.java) return@runCatching
            for (name in listOf("clearTint", "onDarkChangeInternal")) {
                renderer.interceptHookMethod(name) { chain ->
                    val icon = chain.thisObject ?: return@interceptHookMethod chain.proceed()
                    val normal = charging.getBoolean(icon)
                    val fast = quick.getBoolean(icon)
                    if (!normal && !fast) return@interceptHookMethod chain.proceed()
                    try {
                        charging.setBoolean(icon, false)
                        quick.setBoolean(icon, false)
                        chain.proceed()
                    } finally {
                        charging.setBoolean(icon, normal)
                        quick.setBoolean(icon, fast)
                    }
                }
            }
        }.onFailure(onFailure)
    }
}
