package com.sevtinge.hyperceiler.home;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.sevtinge.hyperceiler.dashboard.SubSettings;
import com.sevtinge.hyperceiler.home.adapter.ProxyHeaderViewAdapter;
import com.sevtinge.hyperceiler.home.banner.HomePageBannerHelper;
import com.sevtinge.hyperceiler.home.helper.CantSeeAppsFragment;
import com.sevtinge.hyperceiler.home.tips.HomePageTipHelper;
import com.sevtinge.hyperceiler.home.utils.HeaderManager;
import com.sevtinge.hyperceiler.utils.SettingLauncherHelper;

import java.util.List;

public class HomePageHeaderHelper {

    public static void refreshAll(Context context, ProxyHeaderViewAdapter adapter, View.OnClickListener listener) {
        if (context == null || adapter == null) {
            return;
        }

        refreshHeaderViews(context, adapter, listener);
        adapter.setFooterVisible(HeaderManager.shouldShowCantSeeAppsGuide(context));
    }

    private static void refreshHeaderViews(Context context, ProxyHeaderViewAdapter adapter, View.OnClickListener listener) {
        LinearLayout masterContainer = adapter.getHeader();
        boolean isNewContainer = masterContainer == null;
        if (isNewContainer) {
            masterContainer = new LinearLayout(context);
            masterContainer.setOrientation(LinearLayout.VERTICAL);
            masterContainer.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            masterContainer.removeAllViews();
        }

        List<View> bannerViews = HomePageBannerHelper.getBannerViews(context, listener);
        for (View view : bannerViews) {
            removeFromParent(view);
            masterContainer.addView(view);
        }

        View tipView = HomePageTipHelper.getTipView(context);
        if (tipView != null) {
            removeFromParent(tipView);
            masterContainer.addView(tipView);
        }

        if (masterContainer.getChildCount() == 0) {
            adapter.setHeader(null);
        } else if (isNewContainer) {
            adapter.setHeader(masterContainer);
        }
    }

    // 列表请求末项时才加载引导布局，沿用上游列表所在页面的主题。
    public static View createCantSeeAppsGuideView(Context context) {
        LayoutInflater inflater = LayoutInflater.from(context);
        View view = inflater.inflate(com.sevtinge.hyperceiler.core.R.layout.preference_recommend, null, false);
        LinearLayout container = view.findViewById(com.sevtinge.hyperceiler.core.R.id.line_layout);
        View itemView = inflater.inflate(com.sevtinge.hyperceiler.core.R.layout.preference_recommend_item, container, false);
        TextView itemTextView = itemView.findViewById(com.sevtinge.hyperceiler.core.R.id.recommend_item);

        if (itemTextView != null) {
            itemTextView.setText(com.sevtinge.hyperceiler.core.R.string.help_cant_see_apps_guide);
        }
        if (container != null) {
            container.addView(itemView);
        }

        View.OnClickListener clickListener = v -> SettingLauncherHelper.onStartSettingsForArguments(
            context,
            SubSettings.class,
            CantSeeAppsFragment.class.getName(),
            com.sevtinge.hyperceiler.core.R.string.help_cant_see_apps_title
        );
        view.setOnClickListener(clickListener);
        itemView.setOnClickListener(clickListener);
        return view;
    }

    private static void removeFromParent(View view) {
        if (view != null && view.getParent() instanceof ViewGroup group) {
            group.removeView(view);
        }
    }
}
