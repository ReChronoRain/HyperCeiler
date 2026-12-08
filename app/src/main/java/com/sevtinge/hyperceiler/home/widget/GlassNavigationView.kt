package com.sevtinge.hyperceiler.home.widget

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import android.view.Menu
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.sevtinge.hyperceiler.R
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShape
import java.util.function.IntConsumer

/**
 * Floating navigation bar rendered with the miuix 4 glass navigation control.
 * The bar refracts the pager content that scrolls underneath it.
 */
class GlassNavigationView(context: Context) : FrameLayout(context) {

    private class NavItem(val id: Int, val label: String, val icon: ImageVector)

    private val surface = ComposeView(context)
    private var items by mutableStateOf<List<NavItem>>(emptyList())
    private var selected by mutableIntStateOf(0)
    private var backdropRevision by mutableIntStateOf(0)

    private var pager: View? = null
    private var pageListener: Any? = null
    private var scrollables: List<View> = emptyList()
    private var scrollFingerprint = 0L
    private var observedTree: ViewTreeObserver? = null

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        if (visibility == View.VISIBLE) refreshBackdropIfScrolled()
        true
    }
    private val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        if (visibility == View.VISIBLE) {
            bindPager()
            collectScrollables()
            bumpBackdrop()
        }
    }

    private val density = resources.displayMetrics.density
    private val barHeightDp = resources.getDimension(R.dimen.switch_view_height) / density
    private val barRadiusDp = resources.getDimension(R.dimen.switch_card_view_radius) / density

    var onSelected: IntConsumer? = null

    init {
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        surface.setContent { MiuixTheme(remember { ThemeController() }) { Content() } }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val observer = viewTreeObserver
        observedTree = observer
        observer.addOnPreDrawListener(preDrawListener)
        observer.addOnGlobalLayoutListener(globalLayoutListener)
        post {
            bindPager()
            collectScrollables()
        }
    }

    override fun onDetachedFromWindow() {
        observedTree?.let { observer ->
            if (observer.isAlive) {
                observer.removeOnPreDrawListener(preDrawListener)
                observer.removeOnGlobalLayoutListener(globalLayoutListener)
            }
        }
        observedTree = null
        unbindPager()
        scrollables = emptyList()
        super.onDetachedFromWindow()
    }

    private fun bindPager() {
        val found = rootView?.findViewById<View>(R.id.vp_fragments) ?: return
        if (found === pager) return
        unbindPager()
        pager = found
        when (found) {
            is ViewPager -> {
                val listener = object : ViewPager.OnPageChangeListener {
                    override fun onPageScrolled(position: Int, offset: Float, offsetPixels: Int) = bumpBackdrop()
                    override fun onPageSelected(position: Int) = refreshPage()
                    override fun onPageScrollStateChanged(state: Int) {
                        if (state == ViewPager.SCROLL_STATE_IDLE) refreshPage()
                    }
                }
                found.addOnPageChangeListener(listener)
                pageListener = listener
            }
            is ViewPager2 -> {
                val callback = object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageScrolled(position: Int, offset: Float, offsetPixels: Int) = bumpBackdrop()
                    override fun onPageSelected(position: Int) = refreshPage()
                    override fun onPageScrollStateChanged(state: Int) {
                        if (state == ViewPager2.SCROLL_STATE_IDLE) refreshPage()
                    }
                }
                found.registerOnPageChangeCallback(callback)
                pageListener = callback
            }
        }
    }

    private fun unbindPager() {
        when (val current = pager) {
            is ViewPager -> (pageListener as? ViewPager.OnPageChangeListener)?.let(current::removeOnPageChangeListener)
            is ViewPager2 -> (pageListener as? ViewPager2.OnPageChangeCallback)?.let(current::unregisterOnPageChangeCallback)
        }
        pager = null
        pageListener = null
    }

    private fun refreshPage() {
        collectScrollables()
        bumpBackdrop()
    }

    /** Collects the scrollers of the mounted pages so their offsets can drive the sample. */
    private fun collectScrollables() {
        val root = pager ?: return
        val found = ArrayList<View>()
        fun walk(view: View) {
            if (view is RecyclerView || view is ScrollView || view is HorizontalScrollView || view is NestedScrollView) {
                found.add(view)
            }
            if (view is android.view.ViewGroup) {
                for (index in 0 until view.childCount) walk(view.getChildAt(index))
            }
        }
        walk(root)
        scrollables = found
        scrollFingerprint = currentScrollFingerprint()
    }

    private fun currentScrollFingerprint(): Long {
        var hash = 0L
        for (view in scrollables) {
            val vertical: Int
            val horizontal: Int
            if (view is RecyclerView) {
                vertical = view.computeVerticalScrollOffset()
                horizontal = view.computeHorizontalScrollOffset()
            } else {
                vertical = view.scrollY
                horizontal = view.scrollX
            }
            hash = hash * 31 + vertical
            hash = hash * 31 + horizontal
        }
        return hash
    }

    private fun refreshBackdropIfScrolled() {
        val pager = pager ?: return
        if (pager.width == 0) return
        val fingerprint = currentScrollFingerprint()
        if (fingerprint != scrollFingerprint) {
            scrollFingerprint = fingerprint
            bumpBackdrop()
        }
    }

    private fun bumpBackdrop() {
        backdropRevision++
    }

    fun submitMenu(menu: Menu, initialIndex: Int) {
        val list = ArrayList<NavItem>(menu.size())
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            if (!item.isVisible) continue
            list.add(NavItem(item.itemId, item.title?.toString().orEmpty(), iconFor(item.itemId)))
        }
        items = list
        selected = initialIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0))
    }

    fun setSelectedIndex(index: Int) {
        if (index != selected) selected = index
    }

    @Composable
    private fun Content() {
        val snapshot = items
        if (snapshot.isEmpty()) return
        val night = isSystemInDarkTheme()
        val backdrop = rememberLayerBackdrop()
        val barItems = remember(snapshot) {
            snapshot.map { GlassNavigationItem(it.icon, it.label, it.label) }
        }

        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize()
                    .layerBackdrop(backdrop)
                    .drawBehind {
                        // Reading the revision re-records the layer when the pager moves.
                        backdropRevision.let { drawPagerContent() }
                    }
            )
            GlassNavigationBar(
                items = barItems,
                selectedIndex = selected,
                onSelect = { onSelected?.accept(it) },
                backdrop = backdrop,
                modifier = Modifier.fillMaxSize(),
                defaultWindowInsetsPadding = false,
                style = GlassDefaults.style(night),
                shape = GlassShape(barRadiusDp.dp),
                visible = true,
                stroke = GlassEdgeStrokes.forTheme(night),
                height = barHeightDp.dp,
                material = GlassMaterials.puredThinGlass(night),
            )
        }
    }

    /** Records the pager pixels behind the bar so the glass can refract them. */
    private fun DrawScope.drawPagerContent() {
        val pager = rootView.findViewById<View>(R.id.vp_fragments) ?: return
        val origin = IntArray(2)
        getLocationInWindow(origin)
        val pagerOrigin = IntArray(2)
        pager.getLocationInWindow(pagerOrigin)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val checkpoint = native.save()
            try {
                native.clipRect(0f, 0f, size.width, size.height)
                native.translate(
                    (pagerOrigin[0] - origin[0]).toFloat(),
                    (pagerOrigin[1] - origin[1]).toFloat(),
                )
                if (native.clipRect(0, 0, pager.width, pager.height)) pager.draw(native)
            } finally {
                native.restoreToCount(checkpoint)
            }
        }
    }

    private fun iconFor(id: Int): ImageVector = when (id) {
        R.id.home_page -> HOME_ICON
        R.id.settings_page -> SETTINGS_ICON
        R.id.about_page -> ABOUT_ICON
        else -> HOME_ICON
    }

    private companion object {
        val HOME_ICON = vector(
            "navigation_home",
            "M466.8,69.8c29.9,-20.3 69.2,-20.2 98.9,0.3L868.9,279.8a87.4,87.4 0,0 1,37.7 " +
                "71.9v481.2c0,48.3 -39.1,87.4 -87.4,87.4L207.5,920.2c-48.3,0 -87.4,-39.1 " +
                "-87.4,-87.4L120.2,352a87.4,87.4 0,0 1,38.2 -72.2zM688.1,701L338.6,701c-24.1,0 " +
                "-43.7,19.6 -43.7,43.7v1c0,24.1 19.6,43.7 43.7,43.7h349.5c24.1,0 43.7,-19.6 " +
                "43.7,-43.7v-1c0,-24.1 -19.6,-43.7 -43.7,-43.7z"
        )

        val SETTINGS_ICON = vector(
            "navigation_settings",
            "M411,79.7c60,-34.6 133.9,-34.6 193.9,0l230.2,132.9c60,34.6 96.9,98.6 " +
                "96.9,167.9v265.8c0,69.3 -37,133.3 -96.9,167.9L604.8,947.1c-60,34.6 " +
                "-133.9,34.6 -193.9,0L180.8,814.2c-60,-34.6 -96.9,-98.6 " +
                "-96.9,-167.9L83.8,380.5c0,-69.3 37,-133.3 96.9,-167.9zM507.9,339.7c-95.9,0 " +
                "-173.7,77.8 -173.7,173.7 0,95.9 77.8,173.7 173.7,173.7 95.9,0 " +
                "173.7,-77.8 173.7,-173.7 0,-95.9 -77.8,-173.7 -173.7,-173.7zM507.9,421.6c50.7,0 " +
                "91.8,41.1 91.8,91.8 0,50.7 -41.1,91.8 -91.8,91.8s-91.8,-41.1 " +
                "-91.8,-91.8c0,-50.7 41.1,-91.8 91.8,-91.8z"
        )

        val ABOUT_ICON = vector(
            "navigation_about",
            "M505.2,68.3c244.3,0 442.4,198.1 442.4,442.4S749.5,953 505.2,953 62.8,754.9 " +
                "62.8,510.6 260.9,68.3 505.2,68.3zM513.4,472.4c-22.6,0 -41,18.3 -41,41v172c0,22.6 " +
                "18.3,41 41,41 22.6,0 41,-18.3 41,-41L554.3,513.4c0,-22.6 -18.3,-41 " +
                "-41,-41zM513.4,330.4c-22.6,0 -41,18.3 -41,41 0,22.6 18.3,41 41,41 22.6,0 " +
                "41,-18.3 41,-41 0,-22.6 -18.3,-41 -41,-41z"
        )

        fun vector(name: String, pathData: String): ImageVector = ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 1024f,
            viewportHeight = 1024f,
        ).addPath(
            pathData = addPathNodes(pathData),
            fill = SolidColor(Color.Black),
        ).build()
    }
}