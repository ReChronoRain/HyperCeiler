package com.sevtinge.hyperceiler.about.widget;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;

import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.controller.BgEffectPainter;
import com.sevtinge.hyperceiler.about.controller.DeviceType;
import com.sevtinge.hyperceiler.about.controller.ThemeMode;
import com.sevtinge.hyperceiler.about.utils.AboutUtils;

/** Owns one painter and one animation callback for the current Fragment view. */
public final class AboutHeaderBackgroundView extends View {
    private static final float MAX_FRAME_SECONDS = 0.05f;
    private static final float PERIOD_SECONDS = 120f;
    private final Runnable mFrame = this::drawNextFrame;
    private BgEffectPainter mPainter;
    private boolean mRequested;
    private boolean mShaderFailed;
    private int mEffectAreaHeightPx;
    private long mLastFrameNanos;
    private float mTime;
    private float mDirection;

    public AboutHeaderBackgroundView(Context context) {
        this(context, null);
    }

    public AboutHeaderBackgroundView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AboutHeaderBackgroundView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mEffectAreaHeightPx = getResources().getDimensionPixelSize(R.dimen.app_logo_area_height);
        showFallback();
    }

    public void startEffect() {
        if (!mRequested) {
            mRequested = true;
            mShaderFailed = false;
            updateEffect();
        }
    }

    public void stopEffect() {
        mRequested = false;
        releasePainter();
    }

    public boolean isRunning() {
        return mPainter != null;
    }

    public void setEffectAreaHeightPx(int heightPx) {
        int area = heightPx > 0 ? heightPx
                : getResources().getDimensionPixelSize(R.dimen.app_logo_area_height);
        if (area != mEffectAreaHeightPx) {
            mEffectAreaHeightPx = area;
            updateEffect();
        }
    }

    private boolean canDraw() {
        return mRequested && !mShaderFailed && isAttachedToWindow() && isShown()
                && getWindowVisibility() == VISIBLE && getWidth() > 0 && getHeight() > 0
                && isHardwareAccelerated() && !AboutUtils.isLiteOrLowDevice();
    }

    /** Only start, visibility, configuration and bounds changes enter this path. */
    private void updateEffect() {
        if (!canDraw()) {
            releasePainter();
            return;
        }
        try {
            if (mPainter == null) {
                mPainter = new BgEffectPainter(getContext().getApplicationContext());
            }
            float width = getWidth();
            float height = getHeight();
            float area = Math.min(height, mEffectAreaHeightPx);
            float xSpan = Math.min(1f, area / width);
            float ySpan = area / height;
            float[] bounds = {(1f - xSpan) / 2f, 1f - ySpan, xSpan, ySpan};
            mPainter.setResolution(width, height);
            mPainter.setType(AboutUtils.isPadDevice() ? DeviceType.TABLET : DeviceType.PHONE,
                    AboutUtils.isDarkMode(getContext()) ? ThemeMode.DARK : ThemeMode.LIGHT, bounds);
            // setType resets shader time. Supply the first frame before removing the static art.
            mTime = 0f;
            mDirection = 1f;
            mLastFrameNanos = System.nanoTime();
            mPainter.updateMaterials(0f);
            setRenderEffect(mPainter.getRenderEffect());
            setBackgroundColor(Color.TRANSPARENT);
            removeCallbacks(mFrame);
            postOnAnimation(mFrame);
        } catch (RuntimeException failure) {
            onShaderError(failure);
        }
    }

    private void drawNextFrame() {
        if (mPainter == null || !canDraw()) {
            releasePainter();
            return;
        }
        long now = System.nanoTime();
        float seconds = Math.min(MAX_FRAME_SECONDS, (now - mLastFrameNanos) * 1.0e-9f);
        mLastFrameNanos = now;
        float next = mTime + mDirection * seconds;
        if (next > PERIOD_SECONDS || next < 0f) {
            next = next > PERIOD_SECONDS ? 2f * PERIOD_SECONDS - next : -next;
            mDirection = -mDirection;
        }
        try {
            mPainter.updateMaterials(next - mTime);
            mTime = next;
            setRenderEffect(mPainter.getRenderEffect());
            postOnAnimation(mFrame);
        } catch (RuntimeException failure) {
            onShaderError(failure);
        }
    }

    private void onShaderError(RuntimeException failure) {
        Log.w("AboutHeader", "Unable to render the animated background", failure);
        mShaderFailed = true;
        releasePainter();
    }

    private void releasePainter() {
        if (mPainter != null) {
            removeCallbacks(mFrame);
            mPainter.stop();
            mPainter = null;
            setRenderEffect(null);
            showFallback();
        }
    }

    private void showFallback() {
        /*setBackgroundResource(AboutUtils.isLandScape(getContext())
                ? R.drawable.lite : R.drawable.device_lite_bg);*/
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible) {
            releasePainter();
        } else if (mPainter == null) {
            updateEffect();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        releasePainter();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        updateEffect();
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        mShaderFailed = false;
        if (mPainter == null) {
            showFallback();
        }
        updateEffect();
    }
}
