package com.sevtinge.hyperceiler.tab;
import android.util.ArrayMap;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.viewpager.widget.PagerAdapter;

import com.sevtinge.hyperceiler.about.AboutPageFragment;
import com.sevtinge.hyperceiler.home.HomePageFragment;
import com.sevtinge.hyperceiler.settings.SettingsPageFragment;

import java.util.Map;


public class DynamicFragmentPagerAdapter extends PagerAdapter {

    private String mCurrTab;

    private FragmentManager mFragmentManager;
    private Fragment mCurrentPrimaryItem = null;
    private FragmentTransaction mCurTransaction = null;

    private final Map<String, FragmentInfo> mFragmentCache = new ArrayMap<>();

    public DynamicFragmentPagerAdapter(Fragment fragment, String tab) {
        mCurrTab = tab;
        mFragmentManager = fragment.getChildFragmentManager();

        addFragment("HOME", HomePageFragment.class);
        addFragment("SETTINGS", SettingsPageFragment.class);
        addFragment("ABOUT", AboutPageFragment.class);
    }

    public void addFragment(String tag, Class<? extends Fragment> clazz) {
        mFragmentCache.put(tag, new FragmentInfo(tag, clazz, false));
    }

    private String getTabAt(int position) {
        return TabViewModel.getTabAt(position);
    }

    @NonNull
    @Override
    public Object instantiateItem(@NonNull ViewGroup container, int position) {
        String tab = getTabAt(position);
        if (mCurTransaction == null) {
            mCurTransaction = mFragmentManager.beginTransaction();
        }
        Fragment fragment = getFragment(tab, true);
        if (fragment.getFragmentManager() != null) {
            mCurTransaction.attach(fragment);
        } else {
            mCurTransaction.add(container.getId(), fragment, tab);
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
        return mFragmentCache.size();
    }

    @Override
    public int getItemPosition(@NonNull Object object) {
        int size = mFragmentCache.size();
        for (int i = 0; i < size; i++) {
            if (object == mFragmentCache.get(getTabAt(i)).getFragment()) {
                return i;
            }
        }
        return POSITION_NONE; // -2
    }

    public Fragment getFragment(String tag, boolean create) {
        FragmentInfo fi = mFragmentCache.get(tag);
        if (fi == null) {
            if (create) {
                return getFragmentByTab(tag);
            }
            return mFragmentManager.findFragmentByTag(tag);
        }
        Fragment fragmentByTag = mFragmentManager.findFragmentByTag(fi.getTag());
        if (fragmentByTag != null && fi.getClazz() != null && !fragmentByTag.getClass().getName().equals(fi.getClazz().getName())) {
            if (mCurTransaction != null) {
                mCurTransaction.remove(fragmentByTag);
            }
            fi.setFragment(getFragmentByTab(tag));
        }
        if (fi.getFragment() == null) {
            fi.setFragment(fragmentByTag);
        }
        if (create && fi.getFragment() == null) {
            fi.setFragment(getFragmentByTab(tag));
        }
        return fi.getFragment();
    }

    public Fragment getFragmentByTab(String tag) {
        return switch (tag) {
            case "HOME" -> new HomePageFragment();
            case "SETTINGS" -> new SettingsPageFragment();
            case "ABOUT" -> new AboutPageFragment();
            default -> null;
        };
    }

    class FragmentInfo {
        String mTag;
        Class<? extends Fragment> mClazz;
        boolean mLazyInit;

        Fragment mFragment = null;

        FragmentInfo(String tag, Class<? extends Fragment> clazz, boolean lazyInit) {
            mTag = tag;
            mClazz = clazz;
            mLazyInit = lazyInit;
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

        public boolean isLazyInit() {
            return mLazyInit;
        }

        public Class<? extends Fragment> getClazz() {
            return mClazz;
        }
    }
}
