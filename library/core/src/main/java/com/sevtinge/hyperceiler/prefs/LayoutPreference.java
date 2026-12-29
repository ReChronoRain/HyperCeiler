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
package com.sevtinge.hyperceiler.prefs;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.sevtinge.hyperceiler.core.R;

import fan.preference.PreferenceStyle;

public class LayoutPreference extends Preference implements PreferenceStyle {

    private Drawable mBackground;

    private View mRootView;
    private final View.OnClickListener mClickListener = view -> {
        try {
            java.lang.reflect.Method m = Preference.class.getDeclaredMethod("performClick", View.class);
            m.setAccessible(true);
            m.invoke(LayoutPreference.this, view);
        } catch (Exception e) {
            try {
                java.lang.reflect.Method m2 = Preference.class.getMethod("performClick");
                m2.invoke(LayoutPreference.this);
            } catch (Exception ignored) { }
        }
    };

    public LayoutPreference(@NonNull Context context, int layoutResId) {
        this(context, LayoutInflater.from(context).inflate(layoutResId, null, false));
    }

    public LayoutPreference(Context context, View v) {
        super(context);
        setView(v);
    }

    public LayoutPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context, attrs, 0);
    }

    public LayoutPreference(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs, defStyleAttr);
    }

    private void init(Context context, AttributeSet attrs, int defStyleAttr) {
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.LayoutPreference, defStyleAttr, 0);
        int layoutResId = a.getResourceId(R.styleable.LayoutPreference_android_layout, 0);
        if (layoutResId == 0) throw new IllegalArgumentException("LayoutPreference requires a layout to be defined");
        mBackground = a.getDrawable(R.styleable.LayoutPreference_android_background);
        a.recycle();
        setView(LayoutInflater.from(getContext()).inflate(layoutResId, null, false));
    }


    private void setView(View view) {
        setLayoutResource(R.layout.preference_layout_frame);
        mRootView = view;
        setLayoutTitle(getTitle());
        setLayoutBackground(mBackground);
        setShouldDisableView(false);
    }

    @Override
    public void setTitle(CharSequence title) {
        super.setTitle(title);
        // 自定义卡片复用已创建的视图，标题变化时同步更新卡片文字。
        if (mRootView != null) setLayoutTitle(title);
    }

    private void setLayoutTitle(CharSequence title) {
        TextView titleView = findViewById(android.R.id.title);
        if (titleView != null && !TextUtils.isEmpty(title)) {
            titleView.setText(title);
            titleView.setVisibility(View.VISIBLE);
        }
    }

    private void setLayoutBackground(Drawable background) {
        FrameLayout containerView = findViewById(R.id.container);
        if (containerView != null && background != null) {
            containerView.setBackground(background);
        }
    }

    public <T extends View> T findViewById(int id) {
        return mRootView.findViewById(id);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        View itemView = holder.itemView;
        itemView.setOnClickListener(mClickListener);
        itemView.setFocusable(isSelectable());
        itemView.setClickable(isSelectable());
        FrameLayout frameLayout = (FrameLayout) itemView;
        frameLayout.removeAllViews();
        ViewGroup viewGroup = (ViewGroup) mRootView.getParent();
        if (viewGroup != null) viewGroup.removeView(mRootView);
        frameLayout.addView(mRootView);
    }

    @Override
    public boolean isTouchAnimationEnable() {
        return true;
    }

    @Override
    public boolean isCardStyleEnabled() {
        return false;
    }
}
