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
package com.sevtinge.hyperceiler.common.preference;

import android.content.Context;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;

import androidx.preference.PreferenceViewHolder;

import com.sevtinge.hyperceiler.common.utils.GlassPopupBridge;
import com.sevtinge.hyperceiler.common.utils.Os4Appearance;

import fan.preference.DropDownPreference;

/** DropDownPreference whose popup is drawn with the OS4 miuix glass renderer when available. */
public class HyperCeilerDropDownPreference extends DropDownPreference {

    private static final String TAG = "HyperCeilerDropDown";

    public HyperCeilerDropDownPreference(Context context) {
        super(context);
    }

    public HyperCeilerDropDownPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public HyperCeilerDropDownPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public HyperCeilerDropDownPreference(Context context, AttributeSet attrs, int defStyleAttr,
                                         int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        if (!shouldUseGlassPopup()) return;

        View itemView = holder.itemView;
        itemView.setSelected(false);
        itemView.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                    view.setPressed(false);
                    view.playSoundEffect(SoundEffectConstants.CLICK);
                    performClick(view);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    view.setPressed(false);
                    return true;
                default:
                    return false;
            }
        });
    }

    @Override
    protected void performClick(View view) {
        if (!showGlassPopup(view)) {
            super.performClick(view);
        }
    }

    private boolean shouldUseGlassPopup() {
        CharSequence[] entries = getEntries();
        return entries != null && entries.length > 0
            && Os4Appearance.isActive(getContext())
            && GlassPopupBridge.isAvailable();
    }

    private boolean showGlassPopup(View anchor) {
        if (!shouldUseGlassPopup()) return false;
        CharSequence[] entries = getEntries();
        try {
            return GlassPopupBridge.showDropdown(anchor, entries, getValueIndex(), index -> {
                if (index >= 0 && index < entries.length) {
                    setValueIndex(index);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Miuix glass dropdown unavailable, using the View popup", t);
            return false;
        }
    }
}