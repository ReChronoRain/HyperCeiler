package com.sevtinge.hyperceiler.tab;

import android.graphics.Color;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import fan.appcompat.app.ActionBarTransitionListener;
import fan.appcompat.app.Fragment;

public class BaseFragment extends Fragment {

    protected ActionBarTransitionListener mActionBarTransitionListener = new ActionBarTransitionListener() {

        @Override
        public void onActionBarResizing(int toState, float collapseRatio, int heightGap) {}

        @Override
        public void onExpandStateChanged(int newState) {}

        @Override
        public void onOverlayMaskStateChanged(boolean contentNotCovered) {
            applySearchMaskAndFloat(!contentNotCovered);
        }
    };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        initActionBar();
    }

    protected void initActionBar() {
        if (getActionBar() != null) {
            getActionBar().addActionBarTransitionListener(mActionBarTransitionListener);
        }
    }

    protected void applySearchMaskAndFloat(boolean contentNotCovered) {

    }


    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        int menuRes = getMenuRes();
        if (menuRes != 0) {
            getMenuInflater().inflate(menuRes, menu);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();
        onMenuItemSelected(itemId);
        return super.onOptionsItemSelected(item);
    }

    public int getMenuRes() {
        return 0;
    }

    public void onMenuItemSelected(int itemId) {

    }
}
