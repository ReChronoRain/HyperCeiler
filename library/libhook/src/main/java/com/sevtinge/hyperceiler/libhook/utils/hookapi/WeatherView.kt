package com.sevtinge.hyperceiler.libhook.utils.hookapi

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.text.TextUtils
import android.widget.TextView
import androidx.core.net.toUri
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MiuiStub

@SuppressLint("ViewConstructor")
class WeatherView(context: Context?, private val showCity: Boolean) : TextView(context) {

    /** Shared background worker used to execute weather ContentResolver queries off the main thread. */
    companion object {
        private val workerThread by lazy {
            HandlerThread("WeatherViewWorker").apply { start() }
        }
        private val workerHandler by lazy {
            Handler(workerThread.looper)
        }
    }

    private val mContext: Context = context!!
    private val weatherUri = "content://weather/weather".toUri()
    private val mHandler: Handler = object : Handler(mContext.mainLooper) {
        override fun handleMessage(message: Message) {
            val str = message.obj as? String ?: ""
            this@WeatherView.text = if (TextUtils.isEmpty(str)) " " else str
        }
    }
    private val mWeatherObserver = WeatherContentObserver(workerHandler)
    private val mWeatherRunnable: WeatherRunnable

    init {
        mWeatherRunnable = WeatherRunnable()
        context?.contentResolver?.let { resolver ->
            resolver.registerContentObserver(weatherUri, true, mWeatherObserver)
            BaseHook.registerContentObserverHotReloadCleanup(resolver, mWeatherObserver)
        }
        BaseHook.registerHotReloadCleanup {
            workerHandler.removeCallbacks(mWeatherRunnable)
            mHandler.removeCallbacksAndMessages(null)
        }
        updateWeatherInfo()
    }

    private inner class WeatherContentObserver(handler: Handler?) : ContentObserver(handler) {
        override fun onChange(z: Boolean) {
            updateWeatherInfo()
        }
    }

    inner class WeatherRunnable : Runnable {
        override fun run() {
            val str = runCatching {
                var result = ""
                mContext.contentResolver.query(weatherUri, null, null, null, null)?.use { query ->
                    if (query.moveToFirst()) {
                        val city = query.getString(query.getColumnIndexOrThrow("city_name"))
                        val description = query.getString(query.getColumnIndexOrThrow("description"))
                        val temperature = query.getString(query.getColumnIndexOrThrow("temperature"))
                        result = if (showCity) {
                            "$city $description $temperature"
                        } else {
                            "$description $temperature"
                        }
                    }
                }
                result
            }.getOrDefault("")

            mHandler.obtainMessage().apply {
                what = 100
                obj = str
                mHandler.sendMessage(this)
            }
        }
    }

    private fun updateWeatherInfo() {
        workerHandler.removeCallbacks(mWeatherRunnable)
        workerHandler.postDelayed(mWeatherRunnable, 200)
    }

    public override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        workerHandler.removeCallbacks(mWeatherRunnable)
        mHandler.removeCallbacksAndMessages(null)
        runCatching { mContext.contentResolver.unregisterContentObserver(mWeatherObserver) }
    }

    fun startWeatherApp() {
        runCatching {
            val intent = Intent().apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                component = ComponentName(
                    "com.miui.weather2",
                    "com.miui.weather2.ActivityWeatherMain"
                )
            }

            MiuiStub.sysUIProvider.activityStarter.startActivity(intent)
        }
    }

}
