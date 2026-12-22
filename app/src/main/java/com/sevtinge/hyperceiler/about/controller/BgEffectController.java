package com.sevtinge.hyperceiler.about.controller;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import com.sevtinge.hyperceiler.R;

import fan.appcompat.app.ActionBar;
import fan.os.Build;

public class BgEffectController implements Runnable {

    private float[] bound;
    private float mDeltaTime;
    private long mLastGlobalTime;
    private final View mTarget;
    private float mTime;
    private float mTimeDirection = 1.0f;
    private boolean mPaused;
    private boolean mTypeConfigured;
    private View.OnLayoutChangeListener mPendingLayoutListener;

    BgEffectPainter mBgEffectPainter;

    public BgEffectController(View target) {
        mTarget = target;
    }

    public void prepareStaticFrame(Context context, View view, ActionBar actionBar) {
        if (mBgEffectPainter == null) {
            mBgEffectPainter = new BgEffectPainter(mTarget.getContext());
            mPaused = true;
            resetTime();
        }
        if (!mTypeConfigured && view.getParent() instanceof ViewGroup parent
            && parent.getWidth() > 0 && parent.getHeight() > 0) {
            setType(context, view, actionBar);
            mTypeConfigured = true;
        }
        if (mTarget.getWidth() > 0 && mTarget.getHeight() > 0 && mTypeConfigured) {
            renderStaticFrameNow();
        } else {
            scheduleStaticFrameOnLayout(context, view, actionBar);
        }
    }

    private void scheduleStaticFrameOnLayout(Context context, View view, ActionBar actionBar) {
        clearPendingLayoutListener();
        mPendingLayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (mBgEffectPainter == null) {
                clearPendingLayoutListener();
                return;
            }
            if (mTarget.getWidth() > 0 && mTarget.getHeight() > 0
                && view.getParent() instanceof ViewGroup parent
                && parent.getWidth() > 0 && parent.getHeight() > 0) {
                clearPendingLayoutListener();
                if (!mTypeConfigured) {
                    setType(context, view, actionBar);
                    mTypeConfigured = true;
                }
                renderStaticFrameNow();
            }
        };
        mTarget.addOnLayoutChangeListener(mPendingLayoutListener);
    }

    private void clearPendingLayoutListener() {
        if (mPendingLayoutListener != null) {
            mTarget.removeOnLayoutChangeListener(mPendingLayoutListener);
            mPendingLayoutListener = null;
        }
    }

    private void renderStaticFrameNow() {
        if (mBgEffectPainter == null || mTarget.getWidth() <= 0 || mTarget.getHeight() <= 0) {
            return;
        }
        mBgEffectPainter.setResolution(mTarget.getWidth(), mTarget.getHeight());
        mBgEffectPainter.updateMaterials(0f);
        mTarget.setRenderEffect(mBgEffectPainter.getRenderEffect());
        mTarget.invalidate();
    }

    public void start() {
        mPaused = false;
        if (mBgEffectPainter == null) {
            mBgEffectPainter = new BgEffectPainter(mTarget.getContext());
            resetTime();
        } else {
            mLastGlobalTime = System.nanoTime();
        }
        if (mTarget.getWidth() > 0 && mTarget.getHeight() > 0) {
            renderStaticFrameNow();
        }
        mTarget.removeCallbacks(this);
        mTarget.postOnAnimation(this);
    }

    public void pause() {
        mPaused = true;
        mTarget.removeCallbacks(this);
    }

    public void resume() {
        if (mBgEffectPainter == null) {
            return;
        }
        if (mPaused) {
            mPaused = false;
            mLastGlobalTime = System.nanoTime();
            mTarget.removeCallbacks(this);
            mTarget.postOnAnimation(this);
        }
    }

    public boolean isTypeConfigured() {
        return mTypeConfigured;
    }

    @Override
    public void run() {
        if (mBgEffectPainter != null && !mPaused) {
            tickPingPong();
            if (mTarget.getWidth() > 0 && mTarget.getHeight() > 0) {
                mBgEffectPainter.setResolution(mTarget.getWidth(), mTarget.getHeight());
                mBgEffectPainter.updateMaterials(mDeltaTime * mTimeDirection);
                mTarget.setRenderEffect(mBgEffectPainter.getRenderEffect());
                mTarget.invalidate();
            }
            mTarget.postOnAnimation(this);
        }
    }

    private void tickPingPong() {
        long nanoTime = System.nanoTime();
        mDeltaTime = (float) ((nanoTime - mLastGlobalTime) * 1.0E-9d);
        mTime = mTime + (mDeltaTime * mTimeDirection);
        if (mTimeDirection > 0.0f) {
            if (mTime >= 120.0f) {
                mTimeDirection = -1.0f;
            }
        } else if (mTime <= 0.0f) {
            mTimeDirection = 1.0f;
        }
        mLastGlobalTime = nanoTime;
    }

    public void resetTime() {
        mLastGlobalTime = System.nanoTime();
        mTime = 0.0f;
        mTimeDirection = 1.0f;
    }

    public void stop() {
        clearPendingLayoutListener();
        mPaused = true;
        mTypeConfigured = false;
        if (mBgEffectPainter != null) {
            mTarget.removeCallbacks(this);
            mBgEffectPainter.stop();
            mBgEffectPainter = null;
            mTarget.setRenderEffect(null);
            mTarget.invalidate();
        }
    }

    public static boolean isDarkModeEnable(Context context) {
        return (context.getResources().getConfiguration().uiMode & 48) == 32;
    }

    public void setType(Context context, View view, ActionBar actionBar) {
        mTypeConfigured = true;
        resetTime();
        calcAnimationBound(context, view, actionBar);
        if (isDarkModeEnable(context)) {
            if (Build.IS_TABLET) {
                //mBgEffectPainter.setType(BgEffectDataManager.DeviceType.TABLET, BgEffectDataManager.ThemeMode.DARK, this.bound);
                return;
            } else {
                //mBgEffectPainter.setType(BgEffectDataManager.DeviceType.PHONE, BgEffectDataManager.ThemeMode.DARK, this.bound);
                return;
            }
        }
        if (Build.IS_TABLET) {
            //mBgEffectPainter.setType(BgEffectDataManager.DeviceType.TABLET, BgEffectDataManager.ThemeMode.LIGHT, this.bound);
        } else {
            //mBgEffectPainter.setType(BgEffectDataManager.DeviceType.PHONE, BgEffectDataManager.ThemeMode.LIGHT, this.bound);
        }
    }

    private void calcAnimationBound(Context context, View view, ActionBar actionBar) {
        float height = (actionBar != null ? actionBar.getHeight() + 0.0f : 0.0f) + context.getResources().getDimensionPixelSize(R.dimen.app_logo_area_height);
        float height2 = height / ((ViewGroup) view.getParent()).getHeight();
        float width = ((ViewGroup) view.getParent()).getWidth();
        if (width <= height) {
            this.bound = new float[]{0.0f, 1.0f - height2, 1.0f, height2};
        } else {
            this.bound = new float[]{((width - height) / 2.0f) / width, 1.0f - height2, height / width, height2};
        }
    }
}
