package com.sevtinge.hyperceiler.common.base;

import android.content.Context;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.LayoutRes;
import androidx.annotation.MenuRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.common.R;
import com.sevtinge.hyperceiler.common.utils.AppLanguageHelper;
import com.sevtinge.hyperceiler.common.utils.GlassMenuItem;
import com.sevtinge.hyperceiler.common.utils.GlassPopupBridge;
import com.sevtinge.hyperceiler.common.utils.Os4Appearance;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import fan.appcompat.app.AppCompatActivity;
import fan.appcompat.internal.view.menu.BaseMenuPresenter;
import fan.appcompat.internal.view.menu.MenuItemImpl;
import fan.appcompat.internal.view.menu.action.ActionMenuPresenter;
import fan.appcompat.internal.view.menu.action.ActionMenuView;
import fan.appcompat.internal.view.menu.action.EndActionMenuItemView;
import fan.appcompat.internal.view.menu.action.OverflowMenuButton;

public abstract class BaseActivity extends AppCompatActivity {

    protected FrameLayout mContent;
    private Menu mOptionsMenu;
    private View mGlassOverflowAnchor;

    private final ViewTreeObserver.OnGlobalLayoutListener mGlassOverflowLayoutListener =
        this::bindGlassOverflow;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguageHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 设置基础布局
        setContentView(R.layout.activity_base);

        initBaseViews();

        // 子类布局注入
        int contentLayoutId = getContentLayoutId();
        if (contentLayoutId != 0) {
            getLayoutInflater().inflate(contentLayoutId, mContent, true);
        }
        onCreate();
        installGlassOverflow();
    }

    /**
     * 初始化基础视图
     */
    private void initBaseViews() {
        mContent = findViewById(R.id.content);
    }

    /**
     * 获取内容布局ID
     */
    @LayoutRes
    protected abstract int getContentLayoutId();

    /**
     * 初始化 - 子类可重写
     */
    protected void onCreate() {
        // 子类实现具体初始化
    }

    /**
     * 获取菜单资源ID
     */
    @MenuRes
    protected int getMenuResId() {
        return 0; // 默认无菜单
    }

    /**
     * 处理菜单项点击
     */
    protected boolean onMenuItemClick(MenuItem item) {
        return false; // 子类处理返回true
    }


    // ==================== 菜单相关 ====================

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        mOptionsMenu = menu;
        int menuResId = getMenuResId();
        if (menuResId != 0) {
            getMenuInflater().inflate(menuResId, menu);
            getWindow().getDecorView().post(this::bindGlassOverflow);
            return true;
        }
        return super.onCreateOptionsMenu(menu);
    }

    // ==================== Miuix glass overflow ====================

    private void installGlassOverflow() {
        if (!Os4Appearance.isActive(this) || !GlassPopupBridge.isAvailable()) return;
        View decor = getWindow().getDecorView();
        decor.getViewTreeObserver().addOnGlobalLayoutListener(mGlassOverflowLayoutListener);
        decor.post(this::bindGlassOverflow);
    }

    private void bindGlassOverflow() {
        if (isFinishing() || isDestroyed()) return;
        if (mGlassOverflowAnchor != null && isOverflowBound()) return;

        View decor = getWindow().getDecorView();
        int moreId = getResources().getIdentifier("more", "id", getPackageName());
        View overflowItem = findOverflowItem(decor, moreId);
        if (overflowItem != null) {
            mGlassOverflowAnchor = overflowItem;
            overflowItem.setOnClickListener(view -> {
                view.playSoundEffect(SoundEffectConstants.CLICK);
                showGlassOverflow(view);
            });
            return;
        }

        OverflowMenuButton overflow = findOverflowButton(decor);
        if (overflow != null) {
            mGlassOverflowAnchor = overflow;
            overflow.setOnOverflowMenuButtonClickListener(() -> showGlassOverflow(overflow));
        }
    }

    private boolean isOverflowBound() {
        if (!mGlassOverflowAnchor.isAttachedToWindow()) return false;
        if (mGlassOverflowAnchor instanceof EndActionMenuItemView) {
            return mGlassOverflowAnchor.hasOnClickListeners();
        }
        return true;
    }

    private static View findOverflowItem(View view, int moreId) {
        if (moreId != 0 && view instanceof EndActionMenuItemView itemView) {
            MenuItemImpl data = itemView.getItemData();
            if (data != null && data.getItemId() == moreId && itemView.getVisibility() == View.VISIBLE) {
                return itemView;
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findOverflowItem(group.getChildAt(i), moreId);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static OverflowMenuButton findOverflowButton(View view) {
        if (view instanceof OverflowMenuButton overflow && overflow.getVisibility() == View.VISIBLE) {
            return overflow;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                OverflowMenuButton found = findOverflowButton(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void showGlassOverflow(View anchor) {
        // The menu handed to onCreateOptionsMenu is drained after inflation;
        // the action bar presenter owns the live one.
        Menu menu = resolveLiveMenu(anchor);
        if (menu == null) menu = mOptionsMenu;
        List<GlassMenuItem> items = buildGlassMenu(menu);
        if (!items.isEmpty() && GlassPopupBridge.showMenu(anchor, items)) return;
        showSystemOverflow(anchor);
    }

    private static Menu resolveLiveMenu(View anchor) {
        ViewParent parent = anchor.getParent();
        while (parent != null) {
            if (parent instanceof ActionMenuView menuView) {
                ActionMenuPresenter presenter = menuView.getPresenter();
                if (presenter != null) {
                    try {
                        Field field = BaseMenuPresenter.class.getDeclaredField("mMenu");
                        field.setAccessible(true);
                        if (field.get(presenter) instanceof Menu menu && menu.size() > 0) {
                            return menu;
                        }
                    } catch (ReflectiveOperationException ignored) {
                    }
                }
            }
            parent = parent.getParent();
        }
        return null;
    }

    private List<GlassMenuItem> buildGlassMenu(Menu menu) {
        return menu == null ? Collections.emptyList() : buildGlassMenuItems(menu);
    }

    private List<GlassMenuItem> buildGlassMenuItems(Menu menu) {
        List<GlassMenuItem> items = new ArrayList<>();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (!item.isVisible()) continue;
            if (item instanceof MenuItemImpl impl && impl.isActionButton()) continue;
            CharSequence title = item.getTitle();
            if (title == null) continue;

            List<GlassMenuItem> children = item.hasSubMenu()
                ? buildGlassMenuItems(item.getSubMenu()) : null;
            if (children != null && children.isEmpty()) children = null;

            items.add(new GlassMenuItem(
                title.toString(),
                children,
                item.isChecked(),
                item.isEnabled(),
                () -> performMenuAction(item)
            ));
        }
        return items;
    }

    private void performMenuAction(MenuItem item) {
        if (item instanceof MenuItemImpl impl) {
            impl.invoke();
        } else {
            onOptionsItemSelected(item);
        }
    }

    private static void showSystemOverflow(View anchor) {
        ViewParent parent = anchor.getParent();
        while (parent != null) {
            if (parent instanceof ActionMenuView menuView) {
                ActionMenuPresenter presenter = menuView.getPresenter();
                if (presenter != null) presenter.showOverflowMenu();
                return;
            }
            parent = parent.getParent();
        }
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        // 先让子类处理
        if (onMenuItemClick(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    protected void showToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
