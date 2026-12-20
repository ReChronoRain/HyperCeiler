/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter

import android.app.WallpaperColors
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.hardware.HardwareBuffer
import android.media.ImageReader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.get
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiMediaControlPanel
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiMediaViewControllerImpl
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.playerTwoCircleView
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.media.MediaViewColorConfig
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.findFieldOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import java.lang.reflect.Constructor
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

// https://github.com/HowieHChen/XiaomiHelper/blob/6a0e424ad9276205fdf47f523cc6c8bb72e49e7f/app/src/main/kotlin/dev/lackluster/mihelper/hook/rules/systemui/media/MediaControlBgFactory.kt
object MediaControlBgFactory : BaseHook() {

    private const val STYLE_CONTENT_INT = 6

    val ColorSchemeClass by lazy {
        loadClassOrNull("com.android.systemui.monet.ColorScheme", lpparam.classLoader)
    }

    val defaultColorConfig = MediaViewColorConfig(
        Color.WHITE,
        Color.WHITE,
        Color.BLACK,
        Color.BLACK
    )

    val conColorScheme: Constructor<*>? by lazy {
        ColorSchemeClass?.let { colorSchemeClass ->
            runCatching {
                Constructors.find(colorSchemeClass)
                    .filterByParamCount(3)
                    .toList()
                    .first { it.parameterTypes.firstOrNull() == WallpaperColors::class.java }
            }.getOrElse {
                runCatching {
                    Constructors.find(colorSchemeClass)
                        .filterByParamCount(2)
                        .toList()
                        .first { it.parameterTypes.firstOrNull() == WallpaperColors::class.java }
                }.getOrNull()
            }
        }
    }

    private val conColorSchemeParamCount by lazy {
        conColorScheme?.parameterCount ?: 0
    }

    val fldTonalPaletteAllShades by lazy {
        loadClassOrNull("com.android.systemui.monet.TonalPalette", lpparam.classLoader)
            ?.findFieldOrNull("allShades")
    }
    val fldColorSchemeNeutral1 by lazy {
        ColorSchemeClass?.findFieldOrNull("mNeutral1")
            ?: ColorSchemeClass?.findFieldOrNull("neutral1")
    }
    val fldColorSchemeNeutral2 by lazy {
        ColorSchemeClass?.findFieldOrNull("mNeutral2")
            ?: ColorSchemeClass?.findFieldOrNull("neutral2")
    }
    val fldColorSchemeAccent1 by lazy {
        ColorSchemeClass?.findFieldOrNull("mAccent1")
            ?: ColorSchemeClass?.findFieldOrNull("accent1")
    }
    val fldColorSchemeAccent2 by lazy {
        ColorSchemeClass?.findFieldOrNull("mAccent2")
            ?: ColorSchemeClass?.findFieldOrNull("accent2")
    }
    val enumStyleContent: Any? by lazy {
        loadClassOrNull("com.android.systemui.monet.Style", lpparam.classLoader)
            ?.findMethodOrNull { name("valueOf") }
            ?.let { method -> runCatching { method.invoke(null, "CONTENT") }.getOrNull() }
            ?: STYLE_CONTENT_INT
    }

    private val metIconGetBitmap by lazy {
        Icon::class.java.findMethod { name("getBitmap") }
    }

    // WallpaperColors 缓存
    private val artworkColorCache = WeakHashMap<Icon, WallpaperColors>()

    override fun init() {
        playerTwoCircleView
        miuiMediaControlPanel
        miuiMediaViewControllerImpl
        ColorSchemeClass
        conColorScheme
        fldTonalPaletteAllShades
        fldColorSchemeNeutral1
        fldColorSchemeNeutral2
        fldColorSchemeAccent1
        fldColorSchemeAccent2
        enumStyleContent
        metIconGetBitmap
    }

    /**
     * 创建 ColorScheme 实例，自动适配 2/3 参数构造器及 OS4 int 风格参数
     */
    fun newColorScheme(wallpaperColors: WallpaperColors): Any? {
        val constructor = conColorScheme ?: return null
        val styleParam = if (constructor.parameterTypes.lastOrNull() == Int::class.javaPrimitiveType) {
            STYLE_CONTENT_INT
        } else {
            enumStyleContent ?: return null
        }
        return runCatching {
            if (conColorSchemeParamCount == 3) {
                constructor.newInstance(wallpaperColors, true, styleParam)
            } else {
                constructor.newInstance(wallpaperColors, styleParam)
            }
        }.getOrNull()
    }

    fun Context.getScaledBackground(icon: Icon?, width: Int, height: Int): Drawable? {
        val loadDrawable = icon?.loadDrawable(this) ?: return null
        val rect = Rect(0, 0, width, height)
        if (rect.width() > width || rect.height() > height) {
            rect.offset(
                ((width - rect.width()) / 2.0f).toInt(),
                ((height - rect.height()) / 2.0f).toInt()
            )
        }
        loadDrawable.bounds = rect
        return loadDrawable
    }

    /**
     * 带缓存的 WallpaperColors 获取
     */
    fun Context.getCachedWallpaperColor(icon: Icon?): WallpaperColors? {
        val iconType = icon?.type ?: return null
        synchronized(artworkColorCache) {
            artworkColorCache[icon]?.let { return it }
        }
        val colors = if (iconType != Icon.TYPE_BITMAP && iconType != Icon.TYPE_ADAPTIVE_BITMAP) {
            val drawable = icon.loadDrawable(this) ?: return null
            WallpaperColors.fromDrawable(drawable)
        } else {
            val bitmap = metIconGetBitmap.invoke(icon) as? Bitmap
            if (bitmap?.isRecycled == false) {
                WallpaperColors.fromBitmap(bitmap)
            } else {
                null
            }
        }
        if (colors != null) {
            synchronized(artworkColorCache) {
                artworkColorCache[icon] = colors
            }
        }
        return colors
    }

    /**
     * 释放缓存
     */
    fun releaseCachedWallpaperColor() {
        synchronized(artworkColorCache) {
            artworkColorCache.clear()
        }
    }

    fun Bitmap.brightness(): Float {
        var totalBrightness = 0f
        val totalPixels = this.width * this.height / 25

        for (x in 0 until this.width / 5) {
            for (y in 0 until this.height step 5) {
                val pixel = this[x, y]
                val red = Color.red(pixel)
                val green = Color.green(pixel)
                val blue = Color.blue(pixel)
                val brightness = 0.299f * red + 0.587f * green + 0.114f * blue
                totalBrightness += brightness
            }
        }

        return totalBrightness / totalPixels
    }

    fun Bitmap.hardwareBlur(radius: Float): Bitmap {
        val imageReader = ImageReader.newInstance(
            this.width, this.height,
            PixelFormat.RGBA_8888, 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        )
        val renderNode = RenderNode("BlurEffect")
        val hardwareRenderer = HardwareRenderer()

        hardwareRenderer.setSurface(imageReader.surface)
        hardwareRenderer.setContentRoot(renderNode)
        renderNode.setPosition(0, 0, imageReader.width, imageReader.height)
        val blurRenderEffect = RenderEffect.createBlurEffect(
            radius, radius,
            Shader.TileMode.MIRROR
        )
        renderNode.setRenderEffect(blurRenderEffect)

        val renderCanvas = renderNode.beginRecording()
        renderCanvas.drawBitmap(this, 0f, 0f, null)
        renderNode.endRecording()
        hardwareRenderer.createRenderRequest()
            .setWaitForPresent(true)
            .syncAndDraw()

        val image = imageReader.acquireNextImage() ?: throw RuntimeException("No Image")
        val hardwareBuffer = image.hardwareBuffer ?: throw RuntimeException("No HardwareBuffer")
        val bitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, null)
            ?: throw RuntimeException("Create Bitmap Failed")

        hardwareBuffer.close()
        image.close()
        imageReader.close()
        renderNode.discardDisplayList()
        hardwareRenderer.destroy()
        return bitmap.copy(Bitmap.Config.ARGB_8888, false)
    }

    fun Drawable.toSquare(resources: Resources, fill: Boolean, backgroundColor: Int): Drawable {
        if (intrinsicWidth == intrinsicHeight || intrinsicWidth <= 0 || intrinsicHeight <= 0) {
            return this
        } else {
            val finalSize =
                if (fill) min(intrinsicWidth, intrinsicHeight)
                else max(intrinsicWidth, intrinsicHeight)
            val bitmap = createBitmap(finalSize, finalSize)
            val canvas = Canvas(bitmap)
            canvas.drawColor(backgroundColor)
            val deltaW = (intrinsicWidth - finalSize) / 2
            val deltaH = (intrinsicHeight - finalSize) / 2
            this.setBounds(-deltaW, -deltaH, finalSize + deltaW, finalSize + deltaH)
            this.draw(canvas)
            return bitmap.toDrawable(resources)
        }
    }
}
