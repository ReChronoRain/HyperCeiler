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
package com.sevtinge.hyperceiler.hooker.systemui.prefs;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.model.adapter.CardTileAdapter;
import com.sevtinge.hyperceiler.model.adapter.CardTileAddAdapter;

import fan.preference.PreferenceStyle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

public class CardTileEditPreference extends Preference implements PreferenceStyle {

    private static final String CARD_TILES = "prefs_key_systemui_plugin_card_tiles";
    private static final String PREFIX = "List_";
    private final ItemTouchHelper dragHelper = new ItemTouchHelper(new ItemTouchHelperCallback());
    View mItemView;
    RecyclerView mCardTiles;
    RecyclerView mAddCardTiles;
    CardTileAdapter mCardTileAdapter;
    CardTileAddAdapter mAddCardTileAdapter;
    final List<String> mCardData = new ArrayList<>();
    final List<String> mAddCardData = new ArrayList<>();

    public CardTileEditPreference(@NonNull Context context) {
        this(context, null);
    }

    public CardTileEditPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CardTileEditPreference(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setLayoutResource(R.layout.preference_card_tile);
        setSelectable(false);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        dragHelper.attachToRecyclerView(null);
        mItemView = holder.itemView;
        mItemView.setClickable(false);
        mItemView.setFocusable(false);
        mItemView.setLongClickable(false);
        mItemView.setPressed(false);
        mItemView.setOnTouchListener(null);
        mItemView.setForeground(null);
        mCardTiles = mItemView.findViewById(android.R.id.list);
        mAddCardTiles = mItemView.findViewById(R.id.card_tile_add_list);
        initView();
    }

    @Override
    public boolean isCardStyleEnabled() {
        return true;
    }

    @Override
    public boolean isTouchAnimationEnable() {
        return false;
    }

    private void initView() {
        initCardData();
        mCardTileAdapter = new CardTileAdapter(mCardData);
        mAddCardTileAdapter = new CardTileAddAdapter(mAddCardData);

        createCardView(mCardTiles, mCardTileAdapter);
        createCardView(mAddCardTiles, mAddCardTileAdapter);

        dragHelper.attachToRecyclerView(mCardTiles);

        mCardTileAdapter.setOnDataChangeListener((changed, tile) -> onDataSetChanged(tile, true));

        mAddCardTileAdapter.setOnDataChangeListener((changed, tile) -> onDataSetChanged(tile, false));
        setVisibility(PrefsBridge.getBoolean("prefs_key_systemui_plugin_card_tiles_enabled", false));
    }

    @Override
    public void onDetached() {
        dragHelper.attachToRecyclerView(null);
        super.onDetached();
    }

    @Override
    public void onDependencyChanged(@NonNull Preference dependency, boolean disableDependent) {
        setVisibility(!disableDependent);
    }

    private void createCardView(RecyclerView cardView, RecyclerView.Adapter adapter) {
        cardView.setLayoutManager(new GridLayoutManager(getContext(), 2));
        cardView.setAdapter(adapter);
        cardView.setNestedScrollingEnabled(false);
    }

    public void setVisibility(boolean visibility) {
        if (mItemView != null) {
            mItemView.setVisibility(visibility ? View.VISIBLE : View.GONE);
        }
    }

    private void initCardData() {
        // Rebuild both sides from the same snapshot. "List_" is an explicitly empty selection.
        String saved = PrefsBridge.getString(CARD_TILES, "");
        mCardData.clear();
        if (saved == null || saved.isEmpty()) {
            Collections.addAll(mCardData, "wifi", "cell");
        } else {
            String body = saved.startsWith(PREFIX) ? saved.substring(PREFIX.length()) : saved;
            LinkedHashSet<String> selected = new LinkedHashSet<>(Arrays.asList(body.split("\\|")));
            selected.remove("");
            mCardData.addAll(selected);
        }
        mAddCardData.clear();
        Collections.addAll(mAddCardData, getContext().getResources().getStringArray(R.array.card_tile_list));
        mAddCardData.removeAll(mCardData);
    }

    private void onDataSetChanged(String tile, boolean remove) {
        List<String> from = remove ? mCardData : mAddCardData;
        List<String> to = remove ? mAddCardData : mCardData;
        if (to.contains(tile) || !from.remove(tile)) return;
        to.add(tile);
        saveList();
        mAddCardTileAdapter.notifyDataSetChanged();
        mCardTileAdapter.notifyDataSetChanged();
    }

    private void saveList() {
        StringBuilder builder = new StringBuilder();
        for (String tile : mCardData) {
            builder.append(tile).append("|");
        }
        PrefsBridge.putByApp(CARD_TILES, PREFIX + builder);
    }

    public class ItemTouchHelperCallback extends ItemTouchHelper.Callback {

        @Override
        public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
            int dragFlags = ItemTouchHelper.UP|ItemTouchHelper.DOWN|ItemTouchHelper.START|ItemTouchHelper.END;
            int swipeFlags = 0;
            return makeMovementFlags(dragFlags, swipeFlags);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder source, @NonNull RecyclerView.ViewHolder target) {
            int fromPosition = source.getBindingAdapterPosition();
            int toPosition = target.getBindingAdapterPosition();
            if (recyclerView != mCardTiles || recyclerView.getAdapter() != mCardTileAdapter
                || fromPosition < 0 || fromPosition >= mCardData.size()
                || toPosition < 0 || toPosition >= mCardData.size() || fromPosition == toPosition) {
                return false;
            }
            mCardData.add(toPosition, mCardData.remove(fromPosition));
            mCardTileAdapter.notifyItemMoved(fromPosition, toPosition);
            saveList();
            return true;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {

        }
    }
}
