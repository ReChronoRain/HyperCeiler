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
package com.sevtinge.hyperceiler.libhook.rules.downloadsui;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import android.content.res.Resources;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindField;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.FieldMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.util.WeakHashMap;

// 澎湃 OS 4 的旧规则会误清空通知来源，导致有描述的普通任务仍不显示地址。
// 只在确认原厂任务与页面一致后展开地址，字段或布局不匹配时保留原厂结果。
public class AlwaysShowDownloadLink extends BaseHook {
    private Method mShowTaskDetailMethod;
    private Field mDownloadUrl;
    private Field mBoundTask;
    private Method mGetView;
    private WeakReference<Resources> mResources;
    private int mRowId;
    private int mLinkId;
    private int mContentId;
    private int mLabelId;
    // 仅在主线程记录改过布局的控件，不保留下载任务和链接文本。
    private final WeakHashMap<TextView, Boolean> mExpanded = new WeakHashMap<>();

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        Class<?> downloadInfoClass = requiredMember("DownloadInfo", bridge -> bridge.findClass(FindClass.create()
            .excludePackages("androidx")
            .matcher(ClassMatcher.create()
                .usingEqStrings("/s", " | ", "/")
            )).singleOrNull());
        if (downloadInfoClass == null) return false;
        mShowTaskDetailMethod = requiredMember("ShowTaskDetailMatcher", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create()
                .declaredClass(ClassMatcher.create().usingStrings("onEventMainThread noScrollListView="))
                .usingNumbers(4, 8, 0)
                .paramTypes(downloadInfoClass)
                .returnType(void.class)
            )).singleOrNull());
        if (mShowTaskDetailMethod == null || Modifier.isStatic(mShowTaskDetailMethod.getModifiers())
                || mShowTaskDetailMethod.getReturnType() != void.class
                || mShowTaskDetailMethod.getParameterCount() != 1
                || mShowTaskDetailMethod.getParameterTypes()[0] != downloadInfoClass) return false;
        Class<?> owner = mShowTaskDetailMethod.getDeclaringClass();
        // 原厂绑定会同时读来源、描述和地址。直接查找绑定与文件选择共用的地址，避免按字段次序误改来源。
        mDownloadUrl = requiredMember("DownloadBoundUrl", bridge -> bridge.findField(FindField.create()
            .matcher(FieldMatcher.create()
                .declaredClass(downloadInfoClass)
                .type(String.class)
                .addReadMethod(MethodMatcher.create()
                    .usingStrings("android.intent.action.PICK", "com.android.fileexplorer"))
                .addReadMethod(MethodMatcher.create()
                    .declaredClass(owner)
                    .usingNumbers(4, 8, 0)
                    .paramTypes(downloadInfoClass)
                    .returnType(void.class))
            )).singleOrNull());
        mBoundTask = requiredMember("DownloadBoundTask", bridge -> bridge.findField(FindField.create()
            .matcher(FieldMatcher.create()
                .declaredClass(owner)
                .type(downloadInfoClass)
                .addWriteMethod(MethodMatcher.create()
                    .declaredClass(owner)
                    .usingNumbers(4, 8, 0)
                    .paramTypes(downloadInfoClass)
                    .returnType(void.class))
            )).singleOrNull());
        if (!instanceField(mDownloadUrl, downloadInfoClass, String.class)
                || !instanceField(mBoundTask, owner, downloadInfoClass)) return false;
        try {
            // 两个字段在部分原厂版本中并非公开字段，只读取上面已核实所属类和类型的实例字段。
            mDownloadUrl.setAccessible(true);
            mBoundTask.setAccessible(true);
            mGetView = owner.getMethod("getView");
            return View.class.isAssignableFrom(mGetView.getReturnType())
                && !Modifier.isStatic(mGetView.getModifiers());
        } catch (NoSuchMethodException | SecurityException ignored) {
            return false;
        }
    }

    private static boolean instanceField(Field field, Class<?> owner, Class<?> type) {
        return field != null && field.getDeclaringClass() == owner && field.getType() == type
            && !Modifier.isStatic(field.getModifiers());
    }

    @Override
    public void init() {
        chain(mShowTaskDetailMethod, invocation -> {
            Object result = invocation.proceed();
            if (Looper.myLooper() == Looper.getMainLooper()) {
                try {
                    displayLink(invocation.getThisObject(), invocation.getArg(0));
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // 保留原厂处理结果，不记录可能带有私人链接的异常。
                }
            }
            return result;
        });
    }

    // 同一资源对象只解析一次名称。切换资源或首次解析不全时重新确认，不保存页面引用。
    private boolean resolveIds(Resources resources) {
        if (mResources != null && mResources.get() == resources) return true;
        String pkg = "com.android.providers.downloads.ui";
        int row = resources.getIdentifier("from_layout", "id", pkg);
        int link = resources.getIdentifier("from_uri", "id", pkg);
        int content = resources.getIdentifier("from_content", "id", pkg);
        int label = resources.getIdentifier("from_label", "id", pkg);
        if (row == 0 || link == 0 || content == 0 || label == 0) return false;
        mRowId = row;
        mLinkId = link;
        mContentId = content;
        mLabelId = label;
        mResources = new WeakReference<>(resources);
        return true;
    }

    // 只展示普通网络下载地址。子任务、特殊协议及含用户信息字段的网址保留原厂展示。
    private String plainUrl(Object task) throws IllegalAccessException {
        if (task == null || task.getClass() != mDownloadUrl.getDeclaringClass()
                || !(mDownloadUrl.get(task) instanceof String url)) return null;
        try {
            URI parsed = URI.create(url);
            if (parsed.getHost() != null && parsed.getRawUserInfo() == null
                    && ("http".equalsIgnoreCase(parsed.getScheme())
                    || "https".equalsIgnoreCase(parsed.getScheme()))) return url;
        } catch (IllegalArgumentException ignored) {
            // 格式错误也要允许复用控件撤回上次的展开状态。
        }
        return null;
    }

    private void displayLink(Object owner, Object task) throws ReflectiveOperationException {
        // 必须仍绑定本次回调中的同一实例；值相同的新任务也不能沿用旧回调。
        if (owner == null || mBoundTask.get(owner) != task) return;
        if (!(mGetView.invoke(owner) instanceof View root) || !resolveIds(root.getResources())) return;
        View row = root.findViewById(mRowId);
        if (row == null || !(row.findViewById(mLinkId) instanceof TextView link)) return;

        boolean expanded = isExpanded(link);
        if (!expanded && !isOriginalStyle(link)) return;

        String url = visibleRow(root, row, link) ? plainUrl(task) : null;
        updateLink(link, url, expanded);
    }

    private static boolean isOriginalStyle(TextView link) {
        return link.isSingleLine() && link.getMaxLines() == 1
            && link.getEllipsize() == TextUtils.TruncateAt.MIDDLE;
    }

    private boolean isExpanded(TextView link) {
        // 原厂主动调整过的样式优先。重复绑定普通链接时保持展开，避免先收起再展开。
        boolean expanded = mExpanded.containsKey(link);
        if (expanded && (link.isSingleLine() || link.getEllipsize() != null
                || link.getMaxLines() != Integer.MAX_VALUE)) {
            mExpanded.remove(link);
            expanded = false;
        }
        return expanded;
    }

    private boolean visibleRow(View root, View row, TextView link) {
        // 绑定可能早于窗口挂载。原厂隐藏行、缺少配套控件或复用为特殊任务时只恢复样式。
        return root.getVisibility() == View.VISIBLE && row.getVisibility() == View.VISIBLE
            && link.getVisibility() == View.VISIBLE && row.findViewById(mContentId) instanceof TextView
            && row.findViewById(mLabelId) instanceof TextView;
    }

    private void updateLink(TextView link, String url, boolean expanded) {
        if (url == null) {
            if (expanded) {
                mExpanded.remove(link);
                link.setSingleLine(true);
                link.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            }
            return;
        }
        if (!url.contentEquals(link.getText())) link.setText(url);
        if (!expanded) {
            link.setSingleLine(false);
            link.setEllipsize(null);
            mExpanded.put(link, Boolean.TRUE);
        }
    }
}
