package com.sevtinge.hyperceiler.about.widget;

import static com.sevtinge.hyperceiler.utils.PersistConfig.isAprilFoolsThemeView;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.utils.AboutUtils;
import com.sevtinge.hyperceiler.about.utils.EggHelper;
import com.sevtinge.hyperceiler.common.view.CubicEaseOutInterpolater;

import fan.cardview.HyperCardView;
import fan.core.utils.MiuiBlurUtils;

/** Fixed presentation layer. The scrolling placeholder underneath handles version taps and drags. */
public final class AboutHeaderVersionCard extends FrameLayout {

    private final View mLogoView;
    private final ImageView mLogo;
    private final ImageView mTextLogo;
    private final View mVersionLayout;
    private final TextView mVersionName;
    private final HyperCardView mUpdateButton;
    private final TextView mUpdateText;
    private final int mLogoHeight;
    private final int mLogoBottom;
    private final int mButtonMargin;
    private final int mLift;

    private boolean mUpdateAvailable;
    private boolean mPresented;
    private boolean mEntrancePending;
    private ValueAnimator mEntranceAnimator;
    private float mEntrance = 1f;
    private float mOverlap = 1f;
    private float mLogoOpacity = 1f;
    private float mVersionOpacity = 1f;
    private int mScroll;
    private int mInset;

    public AboutHeaderVersionCard(Context context) {
        this(context, null);
    }

    public AboutHeaderVersionCard(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AboutHeaderVersionCard(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        LayoutInflater.from(context).inflate(R.layout.app_version_card, this, true);
        mLogoView = findViewById(R.id.app_logo);
        mLogo = findViewById(R.id.app_logo_view);
        mTextLogo = findViewById(R.id.app_text_logo_view);
        mVersionLayout = findViewById(R.id.version_layout);
        mVersionName = findViewById(R.id.app_version_text);
        mUpdateButton = findViewById(R.id.update_hint_text);
        mUpdateText = findViewById(R.id.update_text);
        mLogoHeight = getResources().getDimensionPixelSize(R.dimen.app_logo_height);
        mLogoBottom = getResources().getDimensionPixelSize(R.dimen.app_logo_bottom);
        mButtonMargin = getResources().getDimensionPixelSize(R.dimen.app_update_btn_margin_bottom);
        mLift = AboutUtils.dp2px(context, AboutUtils.isSplitTabletDevice() ? 27f : 30f);
        setClickable(false);
        setFocusable(false);
        setVersionName(AboutUtils.getAppVersionInCard());
        mUpdateButton.setAccessibilityTraversalBefore(R.id.version_card_click_view);
        applyButtonState();
        applyDefaultLogo();
        EggHelper.addEgg(mLogo);
    }



    private void applyDefaultLogo() {
        int logoView = isAprilFoolsThemeView ? R.drawable.ic_hyperceiler_logo_sp : R.drawable.ic_hyperceiler_logo;
        int logoViewLite = isAprilFoolsThemeView ? R.drawable.ic_hyperceiler_logo_sp_lite : R.drawable.ic_hyperceiler_logo_lite;

        int textView = isAprilFoolsThemeView ? R.drawable.ic_text_logo_sp : R.drawable.ic_text_logo;
        int textViewLite = isAprilFoolsThemeView ? R.drawable.ic_text_logo_lite_sp : R.drawable.ic_text_logo_lite;

        Context context = getContext();

        if (AboutUtils.isBlurEnabled(context)) {

            // Use the same blur container, white mask and three blend passes as VersionCard.
            MiuiBlurUtils.setBackgroundBlur(this, AboutUtils.dp2px(context, 50f));
            MiuiBlurUtils.setViewBlurMode(this, 0);


            mLogo.setBackgroundResource(logoView);
            mTextLogo.setBackgroundResource(textView);


            enableTextBlur(mLogo, true);
            mLogo.setBackgroundResource(logoView);

            enableTextBlur(mTextLogo, true);
            mTextLogo.setBackgroundResource(textView);
        } else {
            mLogo.setBackgroundResource(logoViewLite);
            mTextLogo.setBackgroundResource(textViewLite);
        }
    }

    private void enableTextBlur(View view, boolean blurEnabled) {
        int[] logoColors = {
            getResources().getColor(R.color.app_about_logo_color1),
            getResources().getColor(R.color.app_about_logo_color2),
            getResources().getColor(R.color.app_about_logo_color3)
        };
        int[] modeValue = new int[]{AboutUtils.isDarkMode(getContext()) ? 18 : 19, 100, 106};

        if (blurEnabled) {
            MiuiBlurUtils.setViewBlurMode(view, 3);
            for (int i = 0; i < logoColors.length; i++) {
                MiuiBlurUtils.addBackgroundBlenderColor(view, logoColors[i], modeValue[i]);
            }
        } else {
            MiuiBlurUtils.setViewBlurMode(view, 0);
            MiuiBlurUtils.clearBackgroundBlendConfig(view);
        }
    }

    public void setLogo(@DrawableRes int drawableRes) {
        mLogo.setImageResource(drawableRes);
    }

    public void setLogo(@Nullable Drawable drawable) {
        mLogo.setImageDrawable(drawable);
    }

    public void setVersionName(@Nullable CharSequence name) {
        mVersionName.setText(name);
    }

    public CharSequence getVersionName() {
        return mVersionName.getText();
    }

    public void setUpdateAvailable(boolean available) {
        if (mUpdateAvailable == available) {
            return;
        }
        finishEntranceAnimation();
        mUpdateAvailable = available;
        mEntrancePending = available && mScroll == 0;
        mUpdateButton.setVisibility(available ? VISIBLE : GONE);
        applyScrollAppearance(mScroll, mInset);
    }

    public boolean isUpdateAvailable() {
        return mUpdateAvailable;
    }

    public void setUpdateText(@Nullable CharSequence text) {
        mUpdateText.setText(TextUtils.isEmpty(text)
                ? getResources().getString(com.sevtinge.hyperceiler.core.R.string.version_update) : text);
    }

    public void setOnUpdateClickListener(@Nullable OnClickListener listener) {
        mUpdateButton.setOnClickListener(listener);
        applyButtonState();
    }

    public View getUpdateButton() {
        return mUpdateButton;
    }

    /** Called immediately before drawing, after scroll restoration and layout. */
    void present() {
        if (!isLaidOut() || !isShown()) {
            return;
        }
        boolean firstFrame = !mPresented;
        mPresented = true;
        if (!mEntrancePending) {
            return;
        }
        mEntrancePending = false;
        if (mScroll != 0 || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        // Late updates move the existing logo without fading it out again.
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setStartDelay(100L);
        animator.setDuration(1000L);
        animator.setInterpolator(new CubicEaseOutInterpolater());
        animator.addUpdateListener(value -> {
            mEntrance = (float) value.getAnimatedValue();
            render(firstFrame ? mEntrance : 1f);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                mEntranceAnimator = null;
                mEntrance = 1f;
                render(1f);
            }
        });
        mEntranceAnimator = animator;
        mEntrance = 0f;
        render(firstFrame ? 0f : 1f);
        animator.start();
    }

    void finishEntranceAnimation() {
        if (mEntranceAnimator != null) {
            mEntranceAnimator.end();
        }
    }

    void applyScrollAppearance(int scroll, int inset) {
        mScroll = scroll;
        mInset = inset;
        if (scroll > 0) {
            mEntrancePending = false;
            finishEntranceAnimation();
        }
        int start = AboutHeaderMotion.logoFadeStart(mLogoBottom, mButtonMargin, mLift,
                mUpdateAvailable);
        mLogoOpacity = AboutHeaderMotion.logoOpacity(scroll, inset, start, mLogoHeight);
        mVersionOpacity = AboutHeaderMotion.versionOpacity(scroll, inset, start);
        if (mEntranceAnimator == null) {
            render(1f);
        }
    }

    boolean isVersionCollapsed() {
        return mVersionOpacity == 0f;
    }

    void setUpdateOverlapAlpha(float overlap) {
        if (mOverlap != overlap) {
            mOverlap = overlap;
            applyButtonState();
        }
    }

    private void render(float fadeIn) {
        float translation = mUpdateAvailable ? -mLift * mEntrance : 0f;
        renderLabel(mLogoView, mLogoOpacity, fadeIn, translation);
        renderLabel(mVersionLayout, mVersionOpacity, fadeIn, translation);
        applyButtonState();
    }

    private static void renderLabel(View view, float opacity, float fadeIn, float translation) {
        // The default pivot tracks the center even after a text, width or orientation change.
        float scale = 0.9f + 0.1f * opacity;
        view.setAlpha(opacity * fadeIn);
        view.setTranslationY(translation);
        view.setScaleX(scale);
        view.setScaleY(scale);
    }

    private void applyButtonState() {
        float alpha = mUpdateAvailable ? AboutHeaderMotion.buttonOpacity(mEntrance, mOverlap) : 0f;
        mUpdateButton.setAlpha(alpha);
        boolean interactive = mUpdateButton.hasOnClickListeners()
                && AboutHeaderMotion.buttonInteractive(alpha);
        mUpdateButton.setClickable(interactive);
        mUpdateButton.setFocusable(interactive);
        mUpdateButton.setImportantForAccessibility(interactive
                ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }
}
