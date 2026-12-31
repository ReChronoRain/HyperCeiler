package com.sevtinge.hyperceiler.libhook.rules.systemui.other

import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook

object UnlockClipboard : BaseHook() {
    override fun init() {
        // hook 点来自 淡い夏
        // 解锁原生剪切板编辑框
        // 新方法来自 WOMMO
        val clazzClipboardListener =
            loadClass("com.android.systemui.clipboardoverlay.ClipboardListener")
        // 澎湃 OS 4 手机的列表为只读字段，不能重新赋值。保留原生监听与隐私判断。
        if (isHyperOSVersion(4f) && !isPad()) {
            bindEditor(clazzClipboardListener)
            return
        }
        if (clazzClipboardListener.declaredFields.any { it.name == "sCtsTestPkgList" })
            clazzClipboardListener.findMethod { name("onPrimaryClipChanged"); notAbstract() }.createBeforeHook { param ->
                    val mClipboardManager =
                        // Android 16 changed mClipboardManager to mClipboardManagerForUser
                        param.thisObject.getObjectFieldOrNullAs<ClipboardManager>("mClipboardManagerForUser")
                            ?: param.thisObject.getObjectFieldOrNullAs<ClipboardManager>("mClipboardManager")
                            ?: return@createBeforeHook
                    val primaryClipSource =
                        callMethod(mClipboardManager, "getPrimaryClipSource") as String?
                    val oldList =
                        param.thisObject.getObjectFieldOrNullAs<List<String>>("sCtsTestPkgList")!!
                    val newList = mutableListOf<String>().apply {
                        addAll(oldList)
                        if (!contains(primaryClipSource)) primaryClipSource?.let { add(it) }
                    }
                    param.thisObject.setObjectField("sCtsTestPkgList", newList)
                }
        else clazzClipboardListener.findMethod { name("start"); notAbstract() }.createBeforeHook {
                val mClipboardManager =
                    it.thisObject.getObjectFieldOrNullAs<ClipboardManager>("mClipboardManager")!!
                mClipboardManager.addPrimaryClipChangedListener(it.thisObject as ClipboardManager.OnPrimaryClipChangedListener?)
                it.result = null
            }
    }

    private const val EDITOR = "com.android.systemui.clipboardoverlay.EditTextActivity"
    private const val ACTION_DURATION_MS = 5000L
    private var dismissEditorAction: (() -> Unit)? = null

    private fun bindEditor(listener: Class<*>) {
        val main = Handler(Looper.getMainLooper())
        listener.findMethod { name("onPrimaryClipChanged"); notAbstract() }.createAfterHook { param ->
            val owner = param.thisObject
            if (Looper.myLooper() === main.looper) {
                runCatching { updateEditorAction(owner) }
                    .onFailure { android.util.Log.w("HyperCeiler", "剪贴板入口未显示 " + it.javaClass.simpleName) }
            }
        }
        registerHotReloadCleanup { main.post { dismissEditorAction?.invoke() } }
    }

    // 只读描述信息，不取剪贴板正文。锁屏、其他用户、敏感数据及请求不显示预览的复制均跳过。
    private fun textTimestamp(owner: Any): Long? {
        val tracker = owner.getObjectFieldOrNullAs<Any>("mUserTracker") ?: return null
        if (callMethod(tracker, "getUserHandle") != Process.myUserHandle()) return null
        val lock = owner.getObjectFieldOrNullAs<KeyguardManager>("mKeyguardManagerForUser")
        if (lock?.isDeviceLocked != false || lock.isKeyguardLocked) return null
        val clipboard = owner.getObjectFieldOrNullAs<ClipboardManager>("mClipboardManagerForUser")
        val info = clipboard?.primaryClipDescription ?: return null
        if (info.mimeTypeCount != 1 || info.getMimeType(0) != ClipDescription.MIMETYPE_TEXT_PLAIN) return null
        if (info.extras?.isEmpty == false) return null
        return info.timestamp.takeIf { it > 0 }
    }

    private fun updateEditorAction(owner: Any) {
        dismissEditorAction?.invoke()
        if (owner.getObjectFieldOrNullAs<Any>("mClipboardOverlay") != null) return
        val stamp = textTimestamp(owner) ?: return
        val context = owner.getObjectFieldOrNullAs<Context>("mContext") ?: return
        if (!Settings.canDrawOverlays(context)) return
        val edit = Intent().setClassName(context.packageName, EDITOR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (edit.resolveActivityInfo(context.packageManager, 0) == null) return
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val window = context.createWindowContext(display, type, null)
        val manager = window.getSystemService(WindowManager::class.java) ?: return
        val label = window.resources.getIdentifier("clipboard_editor", "string", context.packageName)
        if (label == 0) return
        val action = Button(window).apply {
            setText(label)
            isAllCaps = false
            filterTouchesWhenObscured = true
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            title = "HyperCeilerClipboardEditor"
            gravity = Gravity.BOTTOM or Gravity.START
            x = (20 * window.resources.displayMetrics.density).toInt()
            y = (88 * window.resources.displayMetrics.density).toInt()
        }
        val timeout = Runnable { if (action.isAttachedToWindow) dismissEditorAction?.invoke() }
        fun dismiss() {
            action.removeCallbacks(timeout)
            dismissEditorAction = null
            manager.removeViewImmediate(action)
        }
        // 点击后交给系统原生编辑器。剪贴板变化或锁屏时不打开旧操作对应的新内容。
        action.setOnClickListener {
            dismiss()
            runCatching {
                if (textTimestamp(owner) == stamp) context.startActivity(edit)
            }.onFailure { android.util.Log.w("HyperCeiler", "剪贴板编辑器未启动 " + it.javaClass.simpleName) }
        }
        manager.addView(action, params)
        dismissEditorAction = ::dismiss
        action.postDelayed(timeout, ACTION_DURATION_MS)
    }
}
