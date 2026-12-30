/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */

package com.sevtinge.hyperceiler.libhook.rules.personalassistant;

import android.view.View;
import android.view.ViewGroup;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * 隐藏负一屏「推荐卡片」板块。
 * <p>
 * 不摘除视图（removeView 会打断 ScrollCellLayout 的滚动动画，触发
 * setHeaderViewVisibleIfCan RuntimeException），而是把推荐区容器
 * recommend_container 设为 GONE：保留视图层级，仅退出布局与绘制。
 * 同时在 RecommendParentView 可见性变更时兜底，防止 PA 动画重新显示。
 */
public class HideRecommendCard extends BaseHook {
    private static final String PA_PACKAGE = "com.miui.personalassistant";
    private static final String RECOMMEND_CONTAINER_ID = "recommend_container";
    private static final String RECOMMEND_CARD_VIEW =
        "com.miui.personalassistant.homepage.recommend.view.RecommendCardView";
    private static final String SCROLL_CELL_LAYOUT =
        "com.miui.personalassistant.homepage.cell.view.ScrollCellLayout";
    private static final String RECOMMEND_PARENT_VIEW =
        "com.miui.personalassistant.homepage.recommend.view.RecommendParentView";

    @Override
    public void init() {
        // 推荐卡片与页面进入时隐藏推荐区
        findAndHookMethod(RECOMMEND_CARD_VIEW, "onEnter", boolean.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                hideRecommendContainer(param.getThisObject());
            }
        });
        findAndHookMethod(SCROLL_CELL_LAYOUT, "onEnter", boolean.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                hideRecommendContainer(param.getThisObject());
            }
        });

        // 兜底：PA 动画或数据刷新把推荐区改回可见时再次隐藏
        findAndHookMethod("android.view.View", "setVisibility", int.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object host = param.getThisObject();
                if (!isRecommendContainer(host)) return;
                View view = (View) host;
                if (view.getVisibility() != View.GONE) {
                    view.setVisibility(View.GONE);
                }
            }
        });
    }

    private static boolean isRecommendContainer(Object host) {
        if (!(host instanceof View)) return false;
        return RECOMMEND_PARENT_VIEW.equals(host.getClass().getName());
    }

    private static void hideRecommendContainer(Object host) {
        if (!(host instanceof View)) return;
        View hostView = (View) host;
        hostView.post(() -> {
            View root = hostView.getRootView();
            if (!(root instanceof ViewGroup)) return;
            int id = root.getResources().getIdentifier(
                RECOMMEND_CONTAINER_ID, "id", PA_PACKAGE);
            if (id == 0) return;
            View container = root.findViewById(id);
            if (container != null) {
                container.setVisibility(View.GONE);
            }
        });
    }
}
