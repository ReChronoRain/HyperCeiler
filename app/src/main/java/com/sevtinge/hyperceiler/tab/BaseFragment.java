package com.sevtinge.hyperceiler.tab;

import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;

import fan.appcompat.app.Fragment;

public class BaseFragment extends Fragment {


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
