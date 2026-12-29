package com.sevtinge.hyperceiler.home.adapter;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.sevtinge.hyperceiler.home.HomePageHeaderHelper;

import fan.recyclerview.card.CardGroupAdapter;

public class ProxyHeaderViewAdapter extends CardGroupAdapter {

    private static final int VIEW_TYPE_HEADER = 256;
    private static final int VIEW_TYPE_FOOTER_HINT = 768;

    private final HeaderAdapter mBaseAdapter;
    private LinearLayout mHeader;
    private boolean mFooterVisible;

    public ProxyHeaderViewAdapter(HeaderAdapter adapter) {
        mBaseAdapter = adapter;
        setHasStableIds(true);
        setNeedItemPressEffect(false);
    }

    @Override
    public void setHasStableIds() {
        setHasStableIds(true);
    }

    public LinearLayout getHeader() {
        return mHeader;
    }

    public void setHeader(LinearLayout header) {
        if (mHeader == header) return;
        boolean replacing = mHeader != null && header != null;
        mHeader = header;
        if (replacing) notifyDataSetChanged();
        else if (header == null) notifyItemRemoved(0);
        else notifyItemInserted(0);
    }

    public void setFooterVisible(boolean visible) {
        if (mFooterVisible == visible) return;
        mFooterVisible = visible;
        int end = headerCount() + mBaseAdapter.getItemCount();
        if (visible) notifyItemInserted(end);
        else notifyItemRemoved(end);
    }

    private int headerCount() {
        return mHeader == null ? 0 : 1;
    }

    @Override
    public int getItemCount() {
        return headerCount() + mBaseAdapter.getItemCount() + (mFooterVisible ? 1 : 0);
    }

    @Override
    public int getItemViewType(int position) {
        int index = position - headerCount();
        if (index < 0) return VIEW_TYPE_HEADER;
        if (mFooterVisible && index == mBaseAdapter.getItemCount()) return VIEW_TYPE_FOOTER_HINT;
        return mBaseAdapter.getItemViewType(index);
    }

    @Override
    public long getItemId(int position) {
        int index = position - headerCount();
        // 普通行的标识为整型散列值。页首和末项各用独立的长整型，避免原有两个无效标识发生冲突。
        if (index < 0) return Long.MIN_VALUE;
        if (index == mBaseAdapter.getItemCount()) return Long.MIN_VALUE + 1;
        return mBaseAdapter.getItemId(index);
    }

    @Override
    public int getItemViewGroup(int position) {
        int index = position - headerCount();
        return index >= 0 && index < mBaseAdapter.getItemCount()
            ? mBaseAdapter.getItem(index).groupId : Integer.MIN_VALUE;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == VIEW_TYPE_HEADER) {
            FixedViewHolder header = new FixedViewHolder(mHeader);
            header.setIsRecyclable(false);
            return header;
        }
        if (viewType == VIEW_TYPE_FOOTER_HINT) {
            return new FixedViewHolder(HomePageHeaderHelper.createCantSeeAppsGuideView(parent.getContext()));
        }
        return mBaseAdapter.onCreateViewHolder(parent, viewType);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        super.onBindViewHolder(holder, position);
        if (holder instanceof HeaderAdapter.HeaderViewHolder row) {
            mBaseAdapter.onBindViewHolder(row, position - headerCount());
        }
        if (position == 0 && holder.itemView.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params
            && (params.topMargin != 0 || params.bottomMargin != 0)) {
            params.topMargin = 0;
            params.bottomMargin = 0;
            holder.itemView.setLayoutParams(params);
        }
    }

    // 列表实际挂载的是外层适配器，内部的滚动监听和回收清理必须随它成对执行。
    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView list) {
        super.onAttachedToRecyclerView(list);
        mBaseAdapter.onAttachedToRecyclerView(list);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView list) {
        mBaseAdapter.onDetachedFromRecyclerView(list);
        super.onDetachedFromRecyclerView(list);
    }

    @Override
    public void onViewAttachedToWindow(@NonNull RecyclerView.ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        if (holder instanceof HeaderAdapter.HeaderViewHolder row) mBaseAdapter.resumeIcon(row);
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof HeaderAdapter.HeaderViewHolder row) mBaseAdapter.onViewRecycled(row);
        super.onViewRecycled(holder);
    }

    private static final class FixedViewHolder extends RecyclerView.ViewHolder {
        FixedViewHolder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
