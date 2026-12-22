package com.sevtinge.hyperceiler.about.widget;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.preference.PreferenceFragmentCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.utils.AboutUtils;

import java.lang.ref.WeakReference;

import fan.springback.view.SpringBackLayout;

/** One binding per Fragment view. Call {@link #init} from onViewCreated after super. */
public final class AboutHeader implements LifecycleEventObserver,
    View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {

    public interface UpdateChecker {
        void check(UpdateResultCallback callback);
    }

    public interface UpdateResultCallback {
        /** May be called from a worker thread. A null label keeps the current text. */
        void onResult(boolean available, @Nullable String buttonText);
    }

    public interface OnScrollChangedListener {
        void onScrollChanged(int scrollY, boolean versionCollapsed);
    }

    private final View mRoot;
    private final Lifecycle mLifecycle;
    private final AboutHeaderBackgroundView mBackground;
    private final AboutHeaderVersionCard mCard;
    private final SpringBackLayout mSpringBack;
    private final NestedScrollView mScrollView;
    private final FrameLayout mSlot;
    private final View mClickView;
    private final int[] mLocation = new int[2];
    private final int mAreaHeight;
    private final int mFadeDistance;
    private ViewTreeObserver mTree;
    private OnScrollChangedListener mScrollChangedListener;
    private int mTopInset;
    private int mLastScroll = -1;
    private boolean mLastCollapsed;
    private boolean mActive = true;
    private boolean mRunning;
    private boolean mDestroyed;
    private int mRequestId;

    private final AboutHeaderBar mBar;
    private boolean mManualInsets;

    private AboutHeader(Fragment fragment, View root, Lifecycle lifecycle) {
        mRoot = root;
        mBar = new AboutHeaderBar(fragment, root);
        mLifecycle = lifecycle;
        mSpringBack = requireView(root, R.id.springview, SpringBackLayout.class);
        mScrollView = requireView(mSpringBack, R.id.scrollview, NestedScrollView.class);
        ViewGroup column = requireView(mScrollView, R.id.scroll_layout, ViewGroup.class);
        mSlot = requireView(column, R.id.prefs_container, FrameLayout.class);
        mClickView = requireView(column, R.id.version_card_click_view, View.class);
        mCard = bindCard(root);
        mBackground = findOrAddBackground(root, mSpringBack);
        wrapWeightedHeight(mSlot);
        mClickView.setFocusable(true);
        mAreaHeight = root.getResources().getDimensionPixelSize(R.dimen.app_logo_area_height);
        mFadeDistance = Math.max(1, AboutUtils.dp2px(root.getContext(), 24f));
        mClickView.setContentDescription(mCard.getVersionName());
        setOnVersionClickListener(null);
        setOnUpdateClickListener(null);
    }

    /** Repeated calls for the same view return its existing controller, including its listeners. */
    @MainThread
    @NonNull
    public static AboutHeader init(@NonNull Fragment fragment) {
        View root = fragment.requireView();
        Object existing = root.getTag(R.id.about_header_binding_tag);
        if (existing instanceof AboutHeader header) {
            return header;
        }
        Lifecycle lifecycle = fragment.getViewLifecycleOwner().getLifecycle();
        if (lifecycle.getCurrentState() == Lifecycle.State.DESTROYED) {
            throw new IllegalStateException("Call AboutHeader.init from onViewCreated");
        }
        AboutHeader header = new AboutHeader(fragment, root, lifecycle);
        if (fragment instanceof PreferenceFragmentCompat preferences) {
            RecyclerView list = preferences.getListView();
            if (list != null) {
                configureList(list);
            }
        }
        root.setTag(R.id.about_header_binding_tag, header);
        root.addOnAttachStateChangeListener(header);
        lifecycle.addObserver(header);
        if (root.isAttachedToWindow()) {
            header.onViewAttachedToWindow(root);
        }
        header.checkForUpdate();
        return header;
    }

    /** Convenience for onCreateView. The supplied content must be unattached. */
    @NonNull
    public static View inflateRoot(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                                   @Nullable View content) {
        View root = inflater.inflate(R.layout.about_header_component, parent, false);
        addContent(root, content);
        return root;
    }

    /** Add a view returned by super.onCreateView or an ordinary layout inflated with false. */
    public static void addContent(@NonNull View root, @Nullable View content) {
        if (content == null) {
            return;
        }
        FrameLayout slot = requireView(root, R.id.prefs_container, FrameLayout.class);
        if (content.getParent() != null) {
            throw new IllegalArgumentException("Inflate the content with attachToRoot=false");
        }
        ViewGroup.LayoutParams params = content.getLayoutParams();
        if (params == null) {
            params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        } else if (params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        slot.addView(content, params);
        if (content instanceof RecyclerView list) {
            configureList(list);
        } else if (content.findViewById(android.R.id.list) instanceof RecyclerView list) {
            configureList(list);
        }
    }

    /** Replace the slot content without replacing the Fragment root or resetting header listeners. */
    public void setContent(@Nullable View content) {
        if (content != null && content.getParent() != null && content.getParent() != mSlot) {
            throw new IllegalArgumentException("Content already belongs to another parent");
        }
        mSlot.removeAllViews();
        addContent(mRoot, content);
    }

    private static void configureList(RecyclerView list) {
        list.setNestedScrollingEnabled(false);
        ViewGroup.LayoutParams params = list.getLayoutParams();
        if (params != null && params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            list.setLayoutParams(params);
        }
        if (list.getParent() instanceof SpringBackLayout innerSpring) {
            innerSpring.setEnabled(false);
            wrapWeightedHeight(innerSpring);
        }
    }

    // Both the legacy slot and fan.preference's inner spring use 0dp + weight.
    // The outer scroll view needs their full measured height.
    private static void wrapWeightedHeight(View view) {
        if (view.getLayoutParams() instanceof LinearLayout.LayoutParams layout
            && layout.height == 0 && layout.weight > 0f) {
            layout.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            layout.weight = 0f;
            view.setLayoutParams(layout);
        }
    }

    public FrameLayout getPrefsContainer() {
        return mSlot;
    }

    public NestedScrollView getScrollView() {
        return mScrollView;
    }

    public SpringBackLayout getSpringBackLayout() {
        return mSpringBack;
    }

    public AboutHeaderVersionCard getVersionCard() {
        return mCard;
    }

    public View getVersionCardClickView() {
        return mClickView;
    }

    public AboutHeaderBackgroundView getBackgroundView() {
        return mBackground;
    }

    public void setLogo(@DrawableRes int drawableRes) {
        mCard.setLogo(drawableRes);
    }

    public void setLogo(@Nullable Drawable drawable) {
        mCard.setLogo(drawable);
    }

    public void setVersionName(@Nullable CharSequence name) {
        mCard.setVersionName(name);
        mClickView.setContentDescription(name);
    }

    public void setUpdateAvailable(boolean available) {
        ++mRequestId;
        mCard.setUpdateAvailable(available);
        syncScroll();
    }

    public void setUpdateText(@Nullable CharSequence text) {
        mCard.setUpdateText(text);
    }

    /** With no custom listener, tapping the version opens the system update screen. */
    public void setOnVersionClickListener(@Nullable View.OnClickListener listener) {
        mClickView.setOnClickListener(listener);
    }

    /** With no custom listener, tapping the update button opens the system update screen. */
    public void setOnUpdateClickListener(@Nullable View.OnClickListener listener) {
        mCard.setOnUpdateClickListener(listener);
    }

    /** Refresh the cached Xiaomi update marker. This is a local read only. */
    @MainThread
    public boolean checkForUpdate() {
        if (mDestroyed) {
            return false;
        }
        boolean available = false;
        try {
            String candidate = Settings.Global.getString(mRoot.getContext().getContentResolver(),
                "miui_new_version");
            available = AboutHeaderUpdate.isAvailable(candidate, AboutUtils.getOsVersionIncremental());
        } catch (SecurityException unavailable) {
            // Some devices restrict access to vendor settings for third-party apps.
        }
        setUpdateAvailable(available);
        return available;
    }

    /** The latest request wins. An explicit setUpdateAvailable also supersedes outstanding checks. */
    @MainThread
    public void checkForUpdate(@NonNull UpdateChecker checker) {
        if (mDestroyed) {
            return;
        }
        int request = ++mRequestId;
        WeakReference<AboutHeader> reference = new WeakReference<>(this);
        checker.check((available, text) -> {
            AboutHeader header = reference.get();
            if (header != null) {
                header.mRoot.getContext().getMainExecutor().execute(() -> {
                    if (!header.mDestroyed && header.mRequestId == request) {
                        if (text != null) {
                            header.setUpdateText(text);
                        }
                        header.setUpdateAvailable(available);
                    }
                });
            }
        });
    }

    /** Request a refresh from Xiaomi's updater service. Success only indicates service startup. */
    public boolean wakeSystemUpdater() {
        if (mDestroyed) {
            return false;
        }
        Intent intent = new Intent()
            .setComponent(new ComponentName("com.android.updater", "com.android.updater.UpdateService"))
            .putExtra("extra_command", 1)
            .putExtra("UpdateService.who", 1);
        try {
            return mRoot.getContext().startService(intent) != null;
        } catch (SecurityException | IllegalStateException | IllegalArgumentException unavailable) {
            return false;
        }
    }

    /** Open an update UI, without requiring privileged access to the updater service. */
    public boolean openSystemUpdater() {
        if (mDestroyed) {
            return false;
        }
        Context context = mRoot.getContext();
        // Xiaomi and some international builds expose explicit activities on older Android releases.
        String action = "android.settings.SYSTEM_UPDATE_SETTINGS";
        Intent[] targets = {
            new Intent().setClassName("com.android.updater", "com.android.updater.UpdateActivity"),
            new Intent(action).setPackage("com.android.updater"),
            new Intent(action).setPackage("com.android.settings"),
            new Intent().setClassName("com.google.android.gms",
                "com.google.android.gms.update.SystemUpdateActivity")
        };
        for (Intent target : targets) {
            try {
                context.startActivity(target);
                return true;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // ROMs expose different packages for the system update activity.
            }
        }
        return false;
    }

    /** Remaining space occupied by an overlay toolbar or navigation bar, in px. */
    public void setContentInsets(int topPx, int bottomPx) {
        mManualInsets = true;
        applyInsets(Math.max(0, topPx), Math.max(0, bottomPx));
    }

    boolean applyInsets(int topPx, int bottomPx) {
        if (mTopInset == topPx && mScrollView.getPaddingBottom() == bottomPx) {
            return false;
        }
        mTopInset = topPx;
        if (mCard.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins
            && margins.topMargin != mTopInset) {
            margins.topMargin = mTopInset;
            mCard.setLayoutParams(margins);
        }
        mScrollView.setPadding(mScrollView.getPaddingLeft(), mTopInset,
            mScrollView.getPaddingRight(), Math.max(0, bottomPx));
        mBackground.setEffectAreaHeightPx(mTopInset + mAreaHeight);
        mLastScroll = -1;
        syncScroll();
        return true;
    }

    /** Optional for pages which stay STARTED while offscreen. */
    public void setActive(boolean active) {
        mActive = active;
        updateRunningState();
    }

    public void setOnScrollChangedListener(@Nullable OnScrollChangedListener listener) {
        mScrollChangedListener = listener;
    }

    @Override
    public void onStateChanged(@NonNull LifecycleOwner source, @NonNull Lifecycle.Event event) {
        if (event == Lifecycle.Event.ON_DESTROY) {
            mDestroyed = true;
            mLifecycle.removeObserver(this);
            mRoot.removeOnAttachStateChangeListener(this);
            onViewDetachedFromWindow(mRoot);
            mRoot.setTag(R.id.about_header_binding_tag, null);
            mClickView.setOnClickListener(null);
            mClickView.setClickable(false);
            mCard.setOnUpdateClickListener(null);
            mScrollChangedListener = null;
        } else {
            updateRunningState();
        }
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View view) {
        ViewTreeObserver tree = view.getViewTreeObserver();
        if (tree != mTree && tree.isAlive()) {
            mTree = tree;
            tree.addOnPreDrawListener(this);
        }
        updateRunningState();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View view) {
        if (mTree != null && mTree.isAlive()) {
            mTree.removeOnPreDrawListener(this);
        }
        mTree = null;
        updateRunningState();
    }

    @Override
    public boolean onPreDraw() {
        // Read both scroll offsets together, including restored positions and spring animation.
        // This keeps each View's single OnScrollChangeListener free for host code.
        updateRunningState();
        if (mRunning) {
            if (!mManualInsets && mBar.syncInsets(this)) {
                // The card margins and scroll padding must take effect in the same frame.
                return false;
            }
            syncScroll();
            mBar.updateTitle(mCard.isVersionCollapsed());
            mCard.present();
        }
        return true;
    }

    private void updateRunningState() {
        boolean run = !mDestroyed && mActive && mTree != null && mRoot.isShown()
            && mRoot.getWindowVisibility() == View.VISIBLE
            && mLifecycle.getCurrentState().isAtLeast(Lifecycle.State.STARTED);
        if (mRunning == run) {
            return;
        }
        mRunning = run;
        if (run) {
            mBar.start();
            mBackground.startEffect();
            mRoot.invalidate();
        } else {
            mBar.stop();
            mBackground.stopEffect();
            mCard.finishEntranceAnimation();
        }
    }

    private void syncScroll() {
        int scroll = AboutHeaderMotion.scroll(mScrollView.getScrollY(), mSpringBack.getScrollY());
        boolean changed = mLastScroll != scroll;
        if (changed) {
            mLastScroll = scroll;
            mCard.applyScrollAppearance(scroll, mTopInset);
            mBackground.setAlpha(AboutHeaderMotion.opacity(scroll, mAreaHeight));
        }
        if (mCard.isUpdateAvailable()) {
            View button = mCard.getUpdateButton();
            float overlap = 1f;
            if (mSlot.getHeight() > 0 && button.getHeight() > 0) {
                button.getLocationInWindow(mLocation);
                int bottom = mLocation[1] + button.getHeight();
                mSlot.getLocationInWindow(mLocation);
                overlap = AboutHeaderMotion.overlap(mLocation[1], bottom, mFadeDistance);
            }
            mCard.setUpdateOverlapAlpha(overlap);
        }
        boolean collapsed = mCard.isVersionCollapsed();
        if (changed || collapsed != mLastCollapsed) {
            mLastCollapsed = collapsed;
            if (mScrollChangedListener != null) {
                mScrollChangedListener.onScrollChanged(scroll, collapsed);
            }
        }
    }

    private static AboutHeaderVersionCard bindCard(View root) {
        View card = root.findViewById(R.id.version_card_view);
        if (card instanceof AboutHeaderVersionCard current) {
            return current;
        }
        // The legacy fragment_about card owns its own polling and requires an ActionBar.
        // Keep its position and margins, leaving the scrolling column and its content intact.
        if (card instanceof VersionCard && card.getParent() instanceof FrameLayout parent) {
            AboutHeaderVersionCard replacement = new AboutHeaderVersionCard(card.getContext());
            replacement.setId(card.getId());
            int index = parent.indexOfChild(card);
            ViewGroup.LayoutParams params = card.getLayoutParams();
            parent.removeViewAt(index);
            parent.addView(replacement, index, params);
            return replacement;
        }
        throw new IllegalArgumentException("Expected AboutHeaderVersionCard at version_card_view");
    }

    private static AboutHeaderBackgroundView findOrAddBackground(View root, View spring) {
        if (root.findViewById(R.id.bgEffectView) == null
            && spring.getParent() instanceof FrameLayout parent) {
            AboutHeaderBackgroundView background = new AboutHeaderBackgroundView(root.getContext());
            background.setId(R.id.bgEffectView);
            parent.addView(background, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return background;
        }
        return requireView(root, R.id.bgEffectView, AboutHeaderBackgroundView.class);
    }

    private static <T extends View> T requireView(View root, int id, Class<T> type) {
        View view = root.findViewById(id);
        if (!type.isInstance(view)) {
            throw new IllegalArgumentException("AboutHeader requires "
                + root.getResources().getResourceEntryName(id) + " of type " + type.getSimpleName());
        }
        return type.cast(view);
    }
}
