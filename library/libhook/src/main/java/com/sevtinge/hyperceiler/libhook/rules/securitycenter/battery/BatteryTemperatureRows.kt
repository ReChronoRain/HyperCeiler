// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import java.util.WeakHashMap

/** The battery tab inflates its temperature TextView from a posted ViewStub task. */
internal class BatteryTemperatureRows(
    private val onError: (Throwable) -> Unit
) : View.OnAttachStateChangeListener {
    private val rows = WeakHashMap<TextView, Boolean>()
    private val updates = ChargeTemperatureUpdates(
        update = { target, label ->
            val row = target as TextView
            if (row.isAttachedToWindow && row.text.toString() != label) row.text = label
        },
        onError = onError
    )
    @Volatile private var closed = false

    @SuppressLint("DiscouragedApi")
    fun afterViewCreated(root: View) {
        if (closed) return
        // Enqueue after the fragment's own inflation work. Never inflate its stub ourselves.
        root.post {
            if (closed) return@post
            runCatching {
                val id = root.resources.getIdentifier("current_temperature_state", "id", "com.miui.securitycenter")
                if (id == 0) return@runCatching
                val row = root.findViewById<View>(id) as? TextView ?: return@runCatching
                if (rows.put(row, true) != null) return@runCatching
                row.addOnAttachStateChangeListener(this)
                if (row.isAttachedToWindow) onViewAttachedToWindow(row)
            }.onFailure(onError)
        }
    }

    override fun onViewAttachedToWindow(view: View) {
        if (closed || view !is TextView) return
        runCatching {
            val context = view.context.applicationContext ?: return
            updates.bind(view, context, view)
        }.onFailure(onError)
    }

    override fun onViewDetachedFromWindow(view: View) {
        updates.unbind(view)
    }

    fun close() {
        closed = true
        updates.close()
        // Only the UI thread touches the weak index and the view listeners.
        val main = Looper.getMainLooper()
        if (Looper.myLooper() == main) removeListeners() else Handler(main).post { removeListeners() }
    }

    private fun removeListeners() {
        rows.keys.toList().forEach { it.removeOnAttachStateChangeListener(this) }
        rows.clear()
    }
}
