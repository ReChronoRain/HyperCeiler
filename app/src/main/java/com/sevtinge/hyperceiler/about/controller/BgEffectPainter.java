package com.sevtinge.hyperceiler.about.controller;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;


import com.sevtinge.hyperceiler.R;

import java.io.InputStream;
import java.util.Objects;
import java.util.Scanner;

import fan.animation.Folme;
import fan.animation.FolmeEase;
import fan.animation.IStateStyle;
import fan.animation.base.AnimConfig;

public class BgEffectPainter {

    AnimConfig animConfig1;
    AnimConfig animConfig2;
    private float cycleCount = 0.0f;
    private float[] endColorValue;
    BgEffectData mBgEffectData;
    BgEffectDataManager mBgEffectDataManager;
    RuntimeShader mBgRuntimeShader;
    Handler mHandler;
    private float[] startColorValue;
    IStateStyle mStateStyle;
    private float uAnimTime = 0.0f;
    private float[] uBgBound = {0.0f, 0.4489f, 1.0f, 0.5511f};
    private float[] uColors = {0.57f, 0.76f, 0.98f, 1.0f, 0.98f, 0.85f, 0.68f, 1.0f, 0.98f, 0.75f, 0.93f, 1.0f, 0.73f, 0.7f, 0.98f, 1.0f};
    private float prevT = 0.0f;
    private float colorInterpT = 0.0f;
    private float gradientSpeed = 1.0f;


    public BgEffectPainter(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            String shader = loadShader(context.getResources(), R.raw.bg_frag);
            Objects.requireNonNull(shader);
            mBgRuntimeShader = new RuntimeShader(shader);

            mHandler = new Handler(Looper.getMainLooper());

            mBgEffectDataManager = new BgEffectDataManager();
            mBgEffectData = mBgEffectDataManager.getData(DeviceType.PHONE, ThemeMode.LIGHT);
            cycleCount = 0.0f;

            mBgRuntimeShader.setFloatUniform("uTranslateY", mBgEffectData.uTranslateY);
            mBgRuntimeShader.setFloatUniform("uPoints", mBgEffectData.uPoints);
            mBgRuntimeShader.setFloatUniform("uColors", uColors);
            mBgRuntimeShader.setFloatUniform("uNoiseScale", mBgEffectData.uNoiseScale);
            mBgRuntimeShader.setFloatUniform("uPointOffset", mBgEffectData.uPointOffset);
            mBgRuntimeShader.setFloatUniform("uPointRadiusMulti", mBgEffectData.uPointRadiusMulti);
            mBgRuntimeShader.setFloatUniform("uSaturateOffset", mBgEffectData.uSaturateOffset);
            mBgRuntimeShader.setFloatUniform("uShadowColorMulti", mBgEffectData.uShadowColorMulti);
            mBgRuntimeShader.setFloatUniform("uShadowColorOffset", mBgEffectData.uShadowColorOffset);
            mBgRuntimeShader.setFloatUniform("uShadowOffset", mBgEffectData.uShadowOffset);
            mBgRuntimeShader.setFloatUniform("uBound", uBgBound);
            mBgRuntimeShader.setFloatUniform("uAlphaMulti", mBgEffectData.uAlphaMulti);
            mBgRuntimeShader.setFloatUniform("uLightOffset", mBgEffectData.uLightOffset);
            mBgRuntimeShader.setFloatUniform("uAlphaOffset", mBgEffectData.uAlphaOffset);
            mBgRuntimeShader.setFloatUniform("uShadowNoiseScale", mBgEffectData.uShadowNoiseScale);

            animConfig1 = new AnimConfig().setEase(FolmeEase.spring(0.9f, 1.3f));
            animConfig2 = new AnimConfig().setEase(FolmeEase.spring(0.9f, 0.6f));
            mStateStyle = Folme.useValue(new Object[]{this});
            float[] gradientColors = mBgEffectData.gradientColors2;
            startColorValue = gradientColors;
            endColorValue = gradientColors;
        }
    }

    public RenderEffect getRenderEffect() {
        return RenderEffect.createShaderEffect(mBgRuntimeShader);
    }

    public void stop() {
        if (mHandler != null) {
            mHandler.removeCallbacksAndMessages(null);
        }
        if (mStateStyle != null) {
            mStateStyle.cancel();
            mStateStyle.clean();
            mStateStyle = null;
        }
    }
    public void updateMaterials(float f) {
        uAnimTime += f * gradientSpeed;
        computeGradientColor();
        mBgRuntimeShader.setFloatUniform("uAnimTime", uAnimTime);
        mBgRuntimeShader.setFloatUniform("uColors", uColors);
    }

    public void setResolution(float f, float f2) {
        mBgRuntimeShader.setFloatUniform("uResolution", f, f2);
    }

    private String loadShader(Resources resources, int i) {
        try {
            InputStream openRawResource = resources.openRawResource(i);
            Scanner scanner = new Scanner(openRawResource);
            StringBuilder builder = new StringBuilder();
            while (scanner.hasNextLine()) {
                builder.append(scanner.nextLine());
                builder.append("\n");
            }
            scanner.close();
            if (openRawResource != null) {
                openRawResource.close();
            }
            return builder.toString();
        } catch (Exception e) {
            Log.e("Error", e.toString());
            return null;
        }
    }

    private void computeGradientColor() {
        double d = uAnimTime / mBgEffectData.colorInterpPeriod;
        float floor = (float) Math.floor((d - Math.floor(d)) * 2.0d);
        if (Math.abs(prevT - floor) > 0.5d) {
            float f = cycleCount;
            if (f % 4.0f == 0.0f) {
                startColorValue = mBgEffectData.gradientColors2;
                endColorValue = mBgEffectData.gradientColors1;
                executeAnim();
            } else if (f % 4.0f == 1.0f) {
                startColorValue = mBgEffectData.gradientColors1;
                endColorValue = mBgEffectData.gradientColors2;
                executeAnim();
            } else if (f % 4.0f == 2.0f) {
                startColorValue = mBgEffectData.gradientColors2;
                endColorValue = mBgEffectData.gradientColors3;
                executeAnim();
            } else if (f % 4.0f == 3.0f) {
                startColorValue = mBgEffectData.gradientColors3;
                endColorValue = mBgEffectData.gradientColors2;
                executeAnim();
            }
            cycleCount += 1.0f;
        }
        prevT = floor;
        linearInterpolate(uColors, startColorValue, endColorValue, colorInterpT);
    }

    private void executeAnim() {
        if (mStateStyle != null) {
            mStateStyle.setTo(new Object[]{"colorInterpT", Float.valueOf(0.0f)});
            mStateStyle.to(new Object[]{"colorInterpT", Float.valueOf(1.0f), animConfig1});
            mStateStyle.to(new Object[]{"gradientSpeed", Float.valueOf(mBgEffectData.gradientSpeedChange), animConfig1});
            mHandler.postDelayed(() -> mStateStyle.to(new Object[]{"gradientSpeed", Float.valueOf(mBgEffectData.gradientSpeedRest), animConfig2}), 300L);
        }
    }

    public static void linearInterpolate(float[] colors, float[] startColors, float[] endColor, float color) {
        for (int i = 0; i < startColors.length; i++) {
            float startColor = startColors[i];
            colors[i] = startColor + ((endColor[i] - startColor) * color);
        }
    }

    public void setType(DeviceType deviceType, ThemeMode themeMode, float[] bounds) {
        uBgBound = bounds;
        mBgRuntimeShader.setFloatUniform("uBound", bounds);
        mBgEffectData = mBgEffectDataManager.getData(deviceType, themeMode);

        uAnimTime = 0.0f;
        float[] gradientColors = mBgEffectData.gradientColors2;
        startColorValue = gradientColors;
        endColorValue = gradientColors;

        mBgRuntimeShader.setFloatUniform("uTranslateY", mBgEffectData.uTranslateY);
        mBgRuntimeShader.setFloatUniform("uPoints", mBgEffectData.uPoints);
        mBgRuntimeShader.setFloatUniform("uNoiseScale", mBgEffectData.uNoiseScale);
        mBgRuntimeShader.setFloatUniform("uPointOffset", mBgEffectData.uPointOffset);
        mBgRuntimeShader.setFloatUniform("uPointRadiusMulti", mBgEffectData.uPointRadiusMulti);
        mBgRuntimeShader.setFloatUniform("uSaturateOffset", mBgEffectData.uSaturateOffset);
        mBgRuntimeShader.setFloatUniform("uShadowColorMulti", mBgEffectData.uShadowColorMulti);
        mBgRuntimeShader.setFloatUniform("uShadowColorOffset", mBgEffectData.uShadowColorOffset);
        mBgRuntimeShader.setFloatUniform("uShadowOffset", mBgEffectData.uShadowOffset);
        mBgRuntimeShader.setFloatUniform("uAlphaMulti", mBgEffectData.uAlphaMulti);
        mBgRuntimeShader.setFloatUniform("uLightOffset", mBgEffectData.uLightOffset);
        mBgRuntimeShader.setFloatUniform("uAlphaOffset", mBgEffectData.uAlphaOffset);
        mBgRuntimeShader.setFloatUniform("uShadowNoiseScale", mBgEffectData.uShadowNoiseScale);
    }
}
