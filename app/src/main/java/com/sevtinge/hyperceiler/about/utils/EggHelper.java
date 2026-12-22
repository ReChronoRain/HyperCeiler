package com.sevtinge.hyperceiler.about.utils;

import static androidx.core.content.ContextCompat.getSystemService;
import static com.sevtinge.hyperceiler.utils.PersistConfig.isAprilFoolsThemeView;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.utils.NotificationHelper;
import com.sevtinge.hyperceiler.utils.PermissionUtils;

import java.security.SecureRandom;
import java.util.Random;

public class EggHelper {


    public static void addEgg(View view) {
        Context context = view.getContext();
        Resources res = context.getResources();
        view.setOnClickListener(v -> {
            if (isAprilFoolsThemeView) {
                showEmojiBurst(v, randomEmoji());
            } else {
                if (Math.random() >= 0.97) {
                    String[] messages = res.getStringArray(R.array.logo_click_egg_messages);
                    int index = new SecureRandom().nextInt(messages.length);
                    String msg = messages[index];
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
                }
            }
        });
        view.setOnLongClickListener(v -> {
            if (Math.random() >= 0.6) {
                String[] messages = res.getStringArray(R.array.logo_click_egg_messages);
                int index = new SecureRandom().nextInt(messages.length);
                String msg = messages[index];

                if (!PermissionUtils.hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)) {
                    Toast.makeText(context, res.getString(R.string.logo_egg_Notification_tips), Toast.LENGTH_SHORT).show();
                    return true;
                } else {
                    NotificationHelper.createEggNotificationChannel(context);
                    // 发送通知
                    NotificationManager notificationManager = getSystemService(context, NotificationManager.class);
                    int notificationId = "logo_channel_id".hashCode();
                    NotificationCompat.Builder builder = new NotificationCompat.Builder(context, "logo_channel_id")
                        .setSmallIcon(R.drawable.ic_hyperceiler)
                        .setContentTitle(res.getString(R.string.logo_egg_NotificationName))
                        .setContentText(msg)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setAutoCancel(true);
                    builder.addExtras(com.sevtinge.hyperceiler.utils.EggHelper.INSTANCE.focusBuild(msg, context));

                    notificationManager.notify(notificationId, builder.build());

                    // 9 秒后自动关闭
                    new Handler(Looper.getMainLooper()).postDelayed(() -> notificationManager.cancel(notificationId), 9000);


                    return true;
                }

            }
            return true;
        });
    }

    private static String randomEmoji() {
        String[] emojis = {"😀","😁","😂","\uD83E\uDEE0","😆","🤪","🤔","🥳","🫪","\uD83E\uDD2F","😎","\uD83E\uDD75","🫪","🔥","👽","👾","🤖","🤡","🐟","🍥","💥","❤\uFE0F","\uD83D\uDCAF","\uD83D\uDC37","\uD83D\uDC16","\uD83D\uDC3D","\uD83D\uDC3E","\uD83E\uDD8A","\uD83E\uDD84","\uD83D\uDC33","\uD83E\uDD90","\uD83C\uDF39","\uD83C\uDF49","♨\uFE0F","⭐","\uD83C\uDF1F","❄\uFE0F","✨","\uD83E\uDDE8","\uD83E\uDD47","\uD83C\uDFB2","\uD83C\uDFB1","\uD83C\uDFB5","\uD83C\uDFB6","\uD83D\uDCBE","\uD83D\uDCBF","\uD83D\uDDA5\uFE0F","\uD83D\uDCA1","\uD83D\uDCB5","\uD83D\uDCB0","\uD83E\uDE99","\uD83D\uDCA3","\uD83D\uDC8A","♿","\uD83D\uDD1D","❓","❗","⁉\uFE0F","\uD83C\uDE50","\uD83C\uDE51","\uD83C\uDFF3\uFE0F\u200D\uD83C\uDF08"};
        return emojis[(int) (Math.random() * emojis.length)];
    }

    private static void showEmojiBurst(View anchor, String emoji) {
        Context context = anchor.getContext();
        if (!(context instanceof Activity)) {
            return;
        }

        Activity activity = (Activity) context;
        FrameLayout decorView = (FrameLayout) activity.getWindow().getDecorView();

        TextView tv = new TextView(context);
        tv.setText(emoji);
        tv.setTextSize(24);

        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        tv.measure(unspecified, unspecified);
        int emojiWidth = tv.getMeasuredWidth();
        int emojiHeight = tv.getMeasuredHeight();

        int[] anchorLoc = new int[2];
        int[] decorLoc = new int[2];
        anchor.getLocationOnScreen(anchorLoc);
        decorView.getLocationOnScreen(decorLoc);

        float startX = anchorLoc[0] - decorLoc[0] + anchor.getWidth() / 2f - emojiWidth / 2f;
        float startY = anchorLoc[1] - decorLoc[1] + anchor.getHeight() / 2f - emojiHeight / 2f;

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = Math.round(startX);
        lp.topMargin = Math.round(startY);

        tv.setAlpha(0f);
        tv.setX(startX);
        tv.setY(startY);

        decorView.addView(tv, lp);

        Random random = new Random();

        long duration = 900 + random.nextInt(500);

        float vx = dp(context, 80) + random.nextFloat() * dp(context, 180);
        if (random.nextBoolean()) {
            vx = -vx;
        }

        float vy = -(dp(context, 280) + random.nextFloat() * dp(context, 220));
        float gravity = dp(context, 700) + random.nextFloat() * dp(context, 500);

        float rotateStart = -30f + random.nextFloat() * 60f;
        float rotateSpeed = -120f + random.nextFloat() * 240f;

        float startScale = 0.8f + random.nextFloat() * 0.4f;
        float peakScale = startScale + 0.2f + random.nextFloat() * 0.3f;

        tv.setScaleX(startScale);
        tv.setScaleY(startScale);
        tv.setRotation(rotateStart);

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new LinearInterpolator());

        float finalVx = vx;
        animator.addUpdateListener(animation -> {
            float fraction = (float) animation.getAnimatedValue();
            float t = fraction * (duration / 1000f);

            float x = startX + finalVx * t;
            float y = startY + vy * t + 0.5f * gravity * t * t;

            tv.setX(x);
            tv.setY(y);

            tv.setRotation(rotateStart + rotateSpeed * t);

            float scale;
            if (fraction < 0.35f) {
                float p = fraction / 0.35f;
                scale = lerp(startScale, peakScale, p);
            } else {
                float p = (fraction - 0.35f) / 0.65f;
                scale = lerp(peakScale, peakScale * 0.85f, p);
            }
            tv.setScaleX(scale);
            tv.setScaleY(scale);

            float alpha;
            if (fraction < 0.05f) {
                alpha = fraction / 0.05f;
            } else if (fraction < 0.55f) {
                alpha = 1f;
            } else {
                float p = (fraction - 0.55f) / 0.45f;
                alpha = 1f - p;
            }
            tv.setAlpha(Math.max(0f, alpha));
        });

        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                decorView.removeView(tv);
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                decorView.removeView(tv);
            }
        });

        tv.post(animator::start);
    }

    private static float dp(Context context, float value) {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.getResources().getDisplayMetrics()
        );
    }

    private static float lerp(float start, float end, float fraction) {
        return start + (end - start) * fraction;
    }
}
