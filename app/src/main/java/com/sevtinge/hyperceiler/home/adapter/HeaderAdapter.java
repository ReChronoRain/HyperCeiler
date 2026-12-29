package com.sevtinge.hyperceiler.home.adapter;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.collection.LruCache;
import androidx.recyclerview.widget.RecyclerView;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.home.Header;
import com.sevtinge.hyperceiler.home.IconTitleLoader;
import com.sevtinge.hyperceiler.home.base.BasePreferenceFragment;

import java.util.List;

public class HeaderAdapter extends RecyclerView.Adapter<HeaderAdapter.HeaderViewHolder> {

    private final Context mContext;
    private final BasePreferenceFragment mFragment;

    private final List<Header> mHeaders;

    private final LayoutInflater mInflater;
    private final int mHeaderIconSize;

    // 滚动状态：快速滚动时跳过异步图标加载
    private boolean mIsScrolling = false;
    private final RecyclerView.OnScrollListener mScrollListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
            boolean wasScrolling = mIsScrolling;
            mIsScrolling = (newState == RecyclerView.SCROLL_STATE_SETTLING);
            if (!wasScrolling || mIsScrolling) return;
            // 仅补齐惯性滚动期间未命中缓存的可见行。尚未上屏的预取行在挂载时补齐。
            for (int i = 0; i < rv.getChildCount(); i++) {
                if (rv.getChildViewHolder(rv.getChildAt(i)) instanceof HeaderViewHolder row) resumeIcon(row);
            }
        }
    };

    // Bitmap 缓存，避免每次 bind 都 createBitmap
    private static final LruCache<Integer, Bitmap> sBitmapCache = new LruCache<Integer, Bitmap>(
        (int) (Runtime.getRuntime().maxMemory() / 1024 / 16)
    ) {
        @Override
        protected int sizeOf(Integer key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    public HeaderAdapter(BasePreferenceFragment fragment, List<Header> headers) {
        mHeaders = headers;
        mFragment = fragment;
        Context themedContext = fragment.getThemedContext();
        mContext = themedContext != null ? themedContext : fragment.getContext();
        mInflater = LayoutInflater.from(mContext);
        mHeaderIconSize = mContext.getResources().getDimensionPixelSize(R.dimen.header_icon_size);
    }

    /**
     * 绑定到 RecyclerView 时注册滚动监听，快速滚动时暂停图标加载
     */
    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        recyclerView.addOnScrollListener(mScrollListener);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        recyclerView.removeOnScrollListener(mScrollListener);
        mIsScrolling = false;
        super.onDetachedFromRecyclerView(recyclerView);
    }

    @Override
    public void onViewRecycled(@NonNull HeaderViewHolder holder) {
        holder.boundHeader = null;
        holder.boundPackageName = null;
        holder.iconPending = false;
        super.onViewRecycled(holder);
    }

    @NonNull
    @Override
    public HeaderViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = null;
        switch (viewType) {
            case 0 ->
                view = mInflater.inflate(fan.preference.R.layout.miuix_preference_category_layout, parent, false);
            case 1 -> {
                view = mInflater.inflate(R.layout.miuix_preference_settings_main_layout, parent, false);
                setExtraParams(parent, view);
            }
        }
        view.setTag(Integer.valueOf(viewType));
        return new HeaderViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull HeaderViewHolder holder, int position) {
        if (position < 0 || position >= mHeaders.size()) return;

        Header header = getItem(position);
        holder.boundHeader = header;
        holder.iconPending = false;
        View itemView = holder.itemView;
        Resources res = mContext.getResources();
        int headerType = getHeaderType(header);
        switch (headerType) {
            case 0 -> {
                holder.title.setText(header.getTitle(res));
                if (TextUtils.isEmpty(holder.title.getText())) {
                    holder.title.setVisibility(View.GONE);
                    itemView.setImportantForAccessibility(4);
                    itemView.setBackgroundResource(R.drawable.settings_preference_category_bg_no_title);
                } else {
                    holder.title.setVisibility(View.VISIBLE);
                    itemView.setBackgroundResource(
                        position == 0 ? R.drawable.settings_preference_category_bg_first :
                            R.drawable.settings_preference_category_bg
                    );
                }
            }
            case 1 -> {
                holder.boundPackageName = header.summary == null ? null : header.summary.toString();
                holder.runtimeLabel.setVisibility(View.GONE);
                holder.title.setText(header.getTitle(res));
                CharSequence summary = header.getSummary(res);
                if (!TextUtils.isEmpty(summary)) {
                    holder.summary.setVisibility(View.VISIBLE);
                    holder.summary.setText(summary);
                } else {
                    holder.summary.setVisibility(View.GONE);
                }
            }
        }
        setIcon(holder, header);
        setEnable(holder, header);
        setClick(holder, header, position);
    }

    private void setExtraParams(ViewGroup parent, View view) {
        View arrowRight = view.findViewById(R.id.arrow_right);
        if (arrowRight != null) {
            arrowRight.setVisibility(View.VISIBLE);
        }
        TypedArray ta = view.getContext().getTheme().obtainStyledAttributes(new int[]{fan.appcompat.R.attr.cardGroupItemForegroundEffect});
        try {
            view.setForeground(ta.getDrawable(0));
        } finally {
            ta.recycle();
        }
    }

    public void setIcon(HeaderViewHolder holder, Header header) {
        if (holder == null) return;
        ImageView iconView = holder.icon;
        if (iconView == null || iconView.getVisibility() == View.GONE) return;

        if (header.iconRes != 0) {
            iconView.setVisibility(View.VISIBLE);
            iconView.setScaleType(ImageView.ScaleType.FIT_XY);

            // 先尝试从缓存获取已缩放的 Bitmap
            int headerIconSize = mHeaderIconSize;
            Bitmap cached = sBitmapCache.get(header.iconRes);
            if (cached != null) {
                iconView.setImageBitmap(cached);
            } else {
                iconView.setImageResource(header.iconRes);
                if (iconView.getDrawable() instanceof BitmapDrawable) {
                    Bitmap bitmap = createBitmap(iconView.getDrawable(), headerIconSize, headerIconSize);
                    sBitmapCache.put(header.iconRes, bitmap);
                    iconView.setImageBitmap(bitmap);
                }
            }

            // 异步加载真实应用图标（不先设资源图标，直接覆盖）
            setIconAndTitle(holder, header);
        } else {
            iconView.setVisibility(View.INVISIBLE);
        }
    }

    private void setEnable(HeaderViewHolder holder, Header header) {
        if (holder != null) {
            if (holder.title != null) {
                holder.title.setEnabled(true);
            }
            if (holder.summary != null) {
                holder.summary.setEnabled(true);
            }
        }
    }

    public void setClick(HeaderViewHolder holder, Header header, int position) {
        holder.itemView.setOnClickListener(v -> mFragment.onHeaderClick(header, position));
    }

    public static Bitmap createBitmap(Drawable drawable, int width, int height) {
        Bitmap createBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(createBitmap);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);
        return createBitmap;
    }

    @Override
    public long getItemId(int position) {
        return mHeaders.get(position).hashCode();
    }

    @Override
    public int getItemCount() {
        if (mHeaders != null) {
            return mHeaders.size();
        }
        return 0;
    }

    @Override
    public int getItemViewType(int position) {
        return getHeaderType(getItem(position));
    }

    public Header getItem(int position) {
        return mHeaders.get(position);
    }

    private int getHeaderType(Header header) {
        if (header.fragment == null && header.intent == null) {
            return 0;
        }
        return 1;
    }

    public class HeaderViewHolder extends RecyclerView.ViewHolder {
        private Header boundHeader;
        private boolean iconPending;

        public ImageView icon;
        public TextView title;
        public TextView summary;
        public TextView value;
        public TextView runtimeLabel;
        private String boundPackageName;
        public ImageView arrowRight;

        public HeaderViewHolder(@NonNull View itemView) {
            super(itemView);
            int viewType = (Integer) itemView.getTag();
            switch (viewType) {
                case 0 -> title = itemView.findViewById(android.R.id.title);
                case 1 -> {
                    arrowRight = itemView.findViewById(R.id.arrow_right);
                    if (arrowRight != null) {
                        arrowRight.setVisibility(View.VISIBLE);
                    }
                    icon = itemView.findViewById(android.R.id.icon);
                    title = itemView.findViewById(android.R.id.title);
                    summary = itemView.findViewById(android.R.id.summary);
                    runtimeLabel = itemView.findViewById(R.id.hyperos_runtime_label);
                    value = itemView.findViewById(fan.preference.R.id.text_right);
                    if (icon != null && icon.getParent() != null) {
                        LinearLayout parent = (LinearLayout) icon.getParent();
                        icon.setMaxHeight(mHeaderIconSize);
                        parent.setMinimumWidth(0);
                    }
                }
            }
        }
    }

    void resumeIcon(HeaderViewHolder holder) {
        if (!mIsScrolling && holder.iconPending && holder.boundHeader != null) {
            holder.iconPending = false;
            setIconAndTitle(holder, holder.boundHeader);
        }
    }

    private void setIconAndTitle(HeaderViewHolder holder, Header header) {
        String pkg = holder.boundPackageName;
        if (header.id == R.id.various || TextUtils.isEmpty(pkg)) return;
        if (mIsScrolling) {
            IconTitleLoader.AppInfo cached = IconTitleLoader.getCached(mContext, pkg, mHeaderIconSize);
            if (cached == null) holder.iconPending = true;
            else showIcon(holder, header, cached);
            return;
        }
        IconTitleLoader.load(mContext, pkg, mHeaderIconSize, info -> {
            if (holder.boundHeader == header && pkg.equals(holder.boundPackageName)
                && holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION) {
                showIcon(holder, header, info);
            }
        });
    }

    private static void showIcon(HeaderViewHolder holder, Header header, IconTitleLoader.AppInfo info) {
        holder.runtimeLabel.setVisibility(info.hyperOsRuntime() ? View.VISIBLE : View.GONE);
        holder.icon.setImageDrawable(info.icon());
        if (header.id != R.id.system_framework) holder.title.setText(info.label());
    }
}
