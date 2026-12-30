// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.various.dialog;

import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.BlurUtils;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.WeakHashMap;

/** 每个面板仅保留一份监听器，热重载时统一还原。 */
final class DialogPanelBackground {
    private final String key;
    // 面板持有监听器。热重载队列不应延长已关闭面板及其背景的生命周期。
    private final WeakHashMap<View, WeakReference<Binding>> bindings = new WeakHashMap<>();
    private volatile boolean closed;

    DialogPanelBackground(String key) {
        this.key = key;
        BaseHook.registerHotReloadCleanup(this::close);
    }

    void bind(View panel) {
        if (closed || Looper.myLooper() != Looper.getMainLooper()) return;
        WeakReference<Binding> ref = bindings.get(panel);
        Binding binding = ref == null ? null : ref.get();
        if (binding == null) {
            trace("绑定面板");
            binding = new Binding();
            panel.addOnAttachStateChangeListener(binding);
            bindings.put(panel, new WeakReference<>(binding));
        }
        if (panel.isAttachedToWindow()) binding.onViewAttachedToWindow(panel);
    }

    // 只在调试版显式打开日志时记录固定阶段名，避免写入弹窗内容和配置值。
    private static void trace(String phase) {
        if (BuildConfig.DEBUG && Log.isLoggable("HCDialogPanel", Log.DEBUG)) {
            Log.d("HCDialogPanel", phase);
        }
    }

    void onMaterialChanged(View panel) {
        if (closed || Looper.myLooper() != Looper.getMainLooper()) return;
        WeakReference<Binding> ref = bindings.get(panel);
        Binding binding = ref == null ? null : ref.get();
        if (binding == null || binding.installed == null || binding.installed != panel.getBackground()) return;
        trace("材质刷新");
        binding.updateMaterial(panel, false);
    }

    private void close() {
        closed = true;
        if (Looper.myLooper() == Looper.getMainLooper()) release();
        else new Handler(Looper.getMainLooper()).post(this::release);
    }

    private void release() {
        bindings.forEach((panel, ref) -> {
            Binding binding = ref.get();
            if (binding != null) {
                panel.removeOnAttachStateChangeListener(binding);
                binding.onViewDetachedFromWindow(panel);
            }
        });
        bindings.clear();
    }

    // 系统视图的材质接口可以共用。圆角接口属于宿主类，只保留到面板分离。
    private record Property(Method getter, Method write, Field fallback) {
        static final Property MATERIAL = resolve(View.class, "PassWindowBlurEnabled", boolean.class);

        static Property resolve(Class<?> type, String name, Class<?> value) {
            try {
                Method write = type.getMethod("set" + name, value);
                if (Modifier.isStatic(write.getModifiers())
                    || (value == float.class && write.getReturnType() != void.class)) return null;
                try {
                    Method getter = type.getMethod("get" + name);
                    if (getter.getReturnType() != value || Modifier.isStatic(getter.getModifiers())) return null;
                    return new Property(getter, write, null);
                } catch (NoSuchMethodException missing) {
                    // 系统设置 37 的新版面板只公开写入方法。仅读取原半径，仍由宿主刷新裁剪。
                    if (value != float.class || !"CornerRadius".equals(name)) return null;
                    Field radius = type.getDeclaredField("mRadius");
                    if (radius.getType() != float.class || Modifier.isStatic(radius.getModifiers())) return null;
                    radius.setAccessible(true);
                    return new Property(null, write, radius);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return null;
            }
        }

        Object read(View panel) throws ReflectiveOperationException {
            return getter != null ? getter.invoke(panel) : fallback.getFloat(panel);
        }
    }

    private final class Binding implements View.OnAttachStateChangeListener {
        private Drawable installed;
        private Drawable previous;
        private Property corners;
        private boolean modernPanel;
        private boolean restoreMaterial;
        private float radius;
        private Float originalRadius;

        // 下载管理的延迟材质任务会把当前背景设为全透明。仅在新面板已装上
        // 自定义背景时暂停它，弹窗后景模糊属于窗口，保持原设置。
        private void updateMaterial(View panel, boolean restore) {
            if (!modernPanel || (restore && !restoreMaterial)) return;
            Property material = Property.MATERIAL;
            if (material == null) return;
            try {
                boolean active = (boolean) material.read(panel);
                if (active == restore) return;
                material.write().invoke(panel, restore);
                restoreMaterial = !restore;
                trace(restore ? "恢复材质" : "暂停材质");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // 部分系统虽提供同名方法，调用时仍可能拒绝。圆角和普通背景继续工作。
            }
        }

        private void updateCorners(View panel, boolean restore) {
            if (corners == null || (restore && originalRadius == null)) return;
            try {
                float current = (float) corners.read(panel);
                if (restore) {
                    // 宿主另行改过圆角时，保留它的新值。
                    if (current == radius) corners.write().invoke(panel, originalRadius);
                } else if (current != radius) {
                    originalRadius = current;
                    corners.write().invoke(panel, radius);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // 保留普通背景，单独的裁剪接口异常不影响旧面板。
            }
        }

        @Override
        public void onViewAttachedToWindow(View panel) {
            if (closed) return;
            if (installed != null && panel.getBackground() == installed) {
                updateMaterial(panel, false);
                updateCorners(panel, false);
                return;
            }
            try {
                BlurUtils.PanelStyle style = BlurUtils.createPanelStyle(panel, key);
                if (closed || style == null) {
                    trace("未安装背景");
                    return;
                }
                previous = panel.getBackground();
                panel.setBackground(style.background());
                installed = style.background();
                Class<?> type = panel.getClass();
                modernPanel = "miuix.appcompat.internal.widget.DialogParentPanel2".equals(type.getName());
                if (modernPanel) {
                    corners = Property.resolve(type, "CornerRadius", float.class);
                }
                trace(modernPanel ? "新版面板" : "普通面板");
                radius = style.radius();
                updateMaterial(panel, false);
                updateCorners(panel, false);
            } catch (Exception | LinkageError ignored) {
                // 创建模糊背景失败时保留原面板。
                trace("背景创建异常");
            }
        }

        @Override
        public void onViewDetachedFromWindow(View panel) {
            if (installed != null && panel.getBackground() == installed) panel.setBackground(previous);
            updateMaterial(panel, true);
            modernPanel = false;
            restoreMaterial = false;
            updateCorners(panel, true);
            originalRadius = null;
            corners = null;
            installed = null;
            previous = null;
        }
    }
}
