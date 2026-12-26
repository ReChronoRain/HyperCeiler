package com.sevtinge.hyperceiler.tab;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar.Tab;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.viewpager.widget.PagerAdapter;

import java.util.ArrayList;

public class DynamicFragmentPagerAdapter extends PagerAdapter {

    private Context mContext;
    private FragmentManager mFragmentManager;

    private Fragment mCurrentPrimaryItem = null;
    private FragmentTransaction mCurTransaction = null;
    private ArrayList<FragmentInfo> mFragmentInfos = new ArrayList<>();

    public DynamicFragmentPagerAdapter(Fragment fragment) {
        mContext = fragment.requireContext();
        mFragmentManager = fragment.getChildFragmentManager();
    }

    /*public DynamicFragmentPagerAdapter(Fragment fragment, String tab) {
        mCurrTab = tab;
        mFragmentManager = fragment.getChildFragmentManager();

        addFragment("HOME", HomePageFragment.class);
        addFragment("SETTINGS", SettingsPageFragment.class);
        addFragment("ABOUT", AboutPageFragment.class);
    }*/

    public int addFragment(Fragment fragment) {
        return addFragment(
            fragment.getClass().getName(),
            fragment.getClass(),
            fragment.getArguments(),
            null,
            false
        );
    }

    int addFragment(String tag, Class<? extends Fragment> clazz, Bundle args, Tab tab, boolean hasActionMenu) {
        boolean isRTL = isRTL();
        if (isRTL) {
            mFragmentInfos.add(0, new FragmentInfo(tag, clazz, args, tab, hasActionMenu));
        } else {
            mFragmentInfos.add(new FragmentInfo(tag, clazz, args, tab, hasActionMenu));
        }
        notifyDataSetChanged();
        return mFragmentInfos.size() - 1;
    }

    int addFragment(String tag, int index, Class<? extends Fragment> clazz, Bundle args, Tab tab, boolean hasActionMenu) {
        FragmentInfo fi = new FragmentInfo(tag, clazz, args, tab, hasActionMenu);
        boolean isRTL = isRTL();
        if (isRTL) {
            int size = mFragmentInfos.size();
            if (index >= size) {
                mFragmentInfos.add(0, fi);
            } else {
                mFragmentInfos.add(toIndexForRTL(index) + 1, fi);
            }
        } else {
            mFragmentInfos.add(index, fi);
        }
        notifyDataSetChanged();
        return index;
    }

    @NonNull
    @Override
    public Object instantiateItem(@NonNull ViewGroup container, int position) {
        if (mCurTransaction == null) {
            mCurTransaction = mFragmentManager.beginTransaction();
        }
        Fragment fragment = getFragment(position, true, false);
        FragmentManager fragmentManager = fragment.getFragmentManager();
        if (fragmentManager != null) {
            mCurTransaction.attach(fragment);
        } else {
            mCurTransaction.add(container.getId(), fragment, mFragmentInfos.get(position).getTag());
        }
        if (fragment != mCurrentPrimaryItem) {
            fragment.setMenuVisibility(false);
            fragment.setUserVisibleHint(false);
        }
        return fragment;
    }

    @Override
    public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
        if (mCurTransaction == null) {
            mCurTransaction = mFragmentManager.beginTransaction();
        }
        mCurTransaction.detach((Fragment) object);
    }

    @Override
    public void finishUpdate(@NonNull ViewGroup container) {
        if (mCurTransaction != null) {
            mCurTransaction.commitAllowingStateLoss();
            mCurTransaction = null;
            mFragmentManager.executePendingTransactions();
        }
    }

    @Override
    public void setPrimaryItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
        Fragment fragment = (Fragment) object;
        if (fragment != mCurrentPrimaryItem) {
            if (mCurrentPrimaryItem != null) {
                mCurrentPrimaryItem.setMenuVisibility(false);
                mCurrentPrimaryItem.setUserVisibleHint(false);
            }
            if (fragment != null) {
                fragment.setMenuVisibility(true);
                fragment.setUserVisibleHint(true);
            }
            mCurrentPrimaryItem = fragment;
        }
    }

    @Override
    public boolean isViewFromObject(@NonNull View view, @NonNull Object o) {
        return ((Fragment) o).getView() == view;
    }

    @Override
    public int getCount() {
        return mFragmentInfos.size();
    }

    @Override
    public int getItemPosition(@NonNull Object object) {
        int size = mFragmentInfos.size();
        for (int i = 0; i < size; i++) {
            if (object == mFragmentInfos.get(i).getFragment()) {
                return i;
            }
        }
        return POSITION_NONE;
    }

    Fragment getFragment(int position, boolean create) {
        return getFragment(position, create, true);
    }

    Fragment getFragment(int position, boolean create, boolean convertRTL) {
        if (mFragmentInfos.isEmpty() || position < 0 || position > mFragmentInfos.size() - 1) {
            return null;
        }
        FragmentInfo fi = this.mFragmentInfos.get(convertRTL ? toIndexForRTL(position) : position);
        if (fi.getFragment() == null) {
            fi.setFragment(mFragmentManager.findFragmentByTag(fi.getTag()));
            if (fi.getFragment() == null && create && fi.getClazz() != null) {
                fi.setFragment(Fragment.instantiate(mContext, fi.getClazz().getName(), fi.getArgs()));
                fi.setClazz(null);
                fi.setArgs(null);
            }
        }
        return fi.getFragment();
    }

    int toIndexForRTL(int index) {
        if (!isRTL()) {
            return index;
        }
        int lastIdx = this.mFragmentInfos.size() - 1;
        if (lastIdx > index) {
            return lastIdx - index;
        }
        return 0;
    }

    boolean isRTL() {
        Configuration config = mContext.getResources().getConfiguration();
        return config.getLayoutDirection() == 1;
    }
    class FragmentInfo {
        String mTag;
        Class<? extends Fragment> mClazz;

        Tab mTab;
        Bundle mArgs;
        boolean mHasActionMenu;

        Fragment mFragment = null;

        FragmentInfo(String tag, Class<? extends Fragment> clazz, Bundle args, Tab tab, boolean hasActionMenu) {
            mTag = tag;
            mClazz = clazz;
            mArgs = args;
            mTab = tab;
            mHasActionMenu = hasActionMenu;
        }

        public Fragment getFragment() {
            return mFragment;
        }

        public void setFragment(Fragment fragment) {
            mFragment = fragment;
        }

        public String getTag() {
            return mTag;
        }

        public Class<? extends Fragment> getClazz() {
            return mClazz;
        }

        public void setClazz(Class<? extends Fragment> clazz) {
            mClazz = clazz;
        }

        public Bundle getArgs() {
            return mArgs;
        }

        public void setArgs(Bundle args) {
            mArgs = args;
        }

        public boolean hasActionMenu() {
            return mHasActionMenu;
        }
    }
}
