package com.sevtinge.hyperceiler.home.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import fan.viewpager.widget.ViewPager;

public class HomeViewPage2 extends ViewPager {


    private long contentRevision;

    @Override
    public void onDescendantInvalidated(@NonNull android.view.View child, @NonNull android.view.View target) {
        super.onDescendantInvalidated(child, target);
        contentRevision++;
    }

    public long getContentRevision() {
        return contentRevision;
    }

    public HomeViewPage2(@NonNull Context context) {
        super(context);
    }

    public HomeViewPage2(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }
}
