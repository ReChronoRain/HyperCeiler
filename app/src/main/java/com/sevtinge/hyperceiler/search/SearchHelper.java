package com.sevtinge.hyperceiler.search;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.Color;
import android.text.TextUtils;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.sevtinge.hyperceiler.BuildConfig;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.common.utils.Os4FeatureStatus;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.home.HomePageFragment;
import com.sevtinge.hyperceiler.hooker.home.HomeOS4AdaptationGate;
import com.sevtinge.hyperceiler.hooker.home.HomeOS4EntryVisibility;
import com.sevtinge.hyperceiler.libhook.utils.api.ThreadPoolManager;
import com.sevtinge.hyperceiler.prefs.LayoutPreference;
import com.sevtinge.hyperceiler.prefs.PreferenceHeader;
import com.sevtinge.hyperceiler.search.data.AppDatabase;
import com.sevtinge.hyperceiler.search.data.ModDao;
import com.sevtinge.hyperceiler.search.data.ModEntity;
import com.sevtinge.hyperceiler.utils.LanguageHelper;

import org.xmlpull.v1.XmlPullParser;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SearchHelper {

    private static final String TAG = "SearchHelper";

    public static final int MARK_COLOR_VIBRANT = Color.parseColor("#277af7");
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String APP_NS = "http://schemas.android.com/apk/res-auto";
    private static final String PREF_INDEX_META = "search_index_meta";
    private static final String KEY_INDEX_FINGERPRINT = "fingerprint";

    // 建表和清空均已持有索引锁，不需要每个页面再锁一次。
    private static final Set<Integer> REGISTERED = new HashSet<>();

    private static final Object INDEX_LOCK = new Object();
    private record GroupMaps(Map<String, String> packages, Map<String, Integer> icons) {}
    private static volatile GroupMaps sGroupMaps = new GroupMaps(Map.of(), Map.of());

    public static Map<String, String> getGroupPackageMap() {
        return sGroupMaps.packages();
    }

    public static Map<String, Integer> getGroupIconMap() {
        return sGroupMaps.icons();
    }

    public static void initIndex(Context context, boolean force) {
        AndroidLog.d(TAG, "initIndex: force = " + force);
        Context appContext = context.getApplicationContext();
        ThreadPoolManager.getInstance().submit(() -> {
            synchronized (INDEX_LOCK) {
                ModDao dao = AppDatabase.getInstance(appContext).modDao();
                String fingerprint = buildIndexFingerprint(appContext);
                SharedPreferences meta = appContext.getSharedPreferences(PREF_INDEX_META, Context.MODE_PRIVATE);
                String storedFingerprint = meta.getString(KEY_INDEX_FINGERPRINT, null);
                boolean fingerprintMatches = fingerprint.equals(storedFingerprint);
                if (force || !fingerprintMatches || dao.getCount() == 0) {
                    rebuildIndex(appContext, dao);
                    meta.edit().putString(KEY_INDEX_FINGERPRINT, fingerprint).apply();
                } else if (sGroupMaps.packages().isEmpty() || sGroupMaps.icons().isEmpty()) {
                    populateGroupMapsOnly(appContext);
                }
            }
        });
    }

    private static String buildIndexFingerprint(Context context) {
        String installation = BuildConfig.VERSION_NAME;
        try {
            installation += "|" + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return BuildConfig.VERSION_CODE + "|" + BuildConfig.GIT_HASH + "|"
            + installation + "|"
            + LanguageHelper.getCurrentLocale(context).toLanguageTag() + "|"
            + isHyperOSVersion(4f);
    }

    private static void populateGroupMapsOnly(Context context) {
        int headersXmlResId = HomePageFragment.getHomeHeadersResourceId();
        if (headersXmlResId == 0) {
            return;
        }
        Resources res = getLocaleResources(context);
        Map<String, String> packages = new LinkedHashMap<>();
        Map<String, Integer> icons = new LinkedHashMap<>();
        try (XmlResourceParser xml = res.getXml(headersXmlResId)) {
            int eventType = xml.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && isPreferenceHeaderTag(xml.getName())) {
                    String titleAttr = xml.getAttributeValue(ANDROID_NS, "title");
                    String summaryAttr = xml.getAttributeValue(ANDROID_NS, "summary");
                    String iconAttr = xml.getAttributeValue(ANDROID_NS, "icon");

                    String groupTitle = resolveStringRef(res, titleAttr);
                    String packageName = resolveStringRef(res, summaryAttr);
                    if (packageName == null) packageName = summaryAttr;
                    int iconResId = resolveResId(iconAttr);

                    if (groupTitle != null && packageName != null) {
                        packages.put(groupTitle, packageName);
                    }
                    if (groupTitle != null && iconResId > 0) {
                        icons.put(groupTitle, iconResId);
                    }
                }
                eventType = xml.next();
            }
        } catch (Throwable t) {
            AndroidLog.e(TAG, "Failed to populate search group maps", t);
            return;
        }
        sGroupMaps = new GroupMaps(Collections.unmodifiableMap(packages), Collections.unmodifiableMap(icons));
    }

    private static void rebuildIndex(Context context, ModDao dao) {
        REGISTERED.clear();
        Resources res = getLocaleResources(context);
        List<ModEntity> entities = new ArrayList<>();

        int headersXmlResId = HomePageFragment.getHomeHeadersResourceId();
        if (headersXmlResId == 0) {
            AndroidLog.e(TAG, "Home headers xml not found!");
            return;
        }

        scanHeaders(res, headersXmlResId, entities);

        AppDatabase.getInstance(context).runInTransaction(() -> {
            dao.deleteAll();
            dao.insertAll(entities);
            AndroidLog.d(TAG, "rebuildIndex: inserted " + entities.size() + " entries");
        });
    }

    private static void scanHeaders(Resources res, int headersXmlResId, List<ModEntity> entities) {
        Map<String, String> packages = new LinkedHashMap<>();
        Map<String, Integer> icons = new LinkedHashMap<>();
        try (XmlResourceParser xml = res.getXml(headersXmlResId)) {
            int eventType = xml.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && isPreferenceHeaderTag(xml.getName())) {
                    String fragment = xml.getAttributeValue(ANDROID_NS, "fragment");
                    String titleAttr = xml.getAttributeValue(ANDROID_NS, "title");
                    String summaryAttr = xml.getAttributeValue(ANDROID_NS, "summary");
                    String inflatedXmlAttr = xml.getAttributeValue(APP_NS, "inflatedXml");
                    String iconAttr = xml.getAttributeValue(ANDROID_NS, "icon");

                    String groupTitle = resolveStringRef(res, titleAttr);
                    String packageName = resolveStringRef(res, summaryAttr);
                    if (packageName == null) packageName = summaryAttr;
                    int inflatedXml = resolveResId(inflatedXmlAttr);
                    int iconResId = resolveResId(iconAttr);

                    if (groupTitle != null && packageName != null) {
                        packages.put(groupTitle, packageName);
                    }
                    if (groupTitle != null && iconResId > 0) {
                        icons.put(groupTitle, iconResId);
                    }

                    if (inflatedXml > 0) {
                        String frag = fragment != null ? fragment : DashboardFragment.class.getName();
                        scanEntryXml(res, frag, inflatedXml, groupTitle, groupTitle, entities);
                    } else if (fragment != null) {
                        int xmlResId = getXmlResIdFromFragment(fragment);
                        if (xmlResId > 0) {
                            scanEntryXml(res, fragment, xmlResId, groupTitle, groupTitle, entities);
                        }
                    }
                }
                eventType = xml.next();
            }
        } catch (Throwable t) {
            AndroidLog.e(TAG, "Failed to scan home headers", t);
            return;
        }
        sGroupMaps = new GroupMaps(Collections.unmodifiableMap(packages), Collections.unmodifiableMap(icons));
    }

    private static void scanEntryXml(Resources res, String fragment, int xmlResId,
                                     String topLevelGroup, String parentBreadcrumb,
                                     List<ModEntity> entities) {
        if (!REGISTERED.add(xmlResId)) return;
        boolean os4 = isHyperOSVersion(4f);

        try (XmlResourceParser xml = res.getXml(xmlResId)) {
            int eventType = xml.getEventType();
            int order = 0;
            String location = null;
            int locationId = 0;
            List<ModEntity> batch = new ArrayList<>();

            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    String tag = xml.getName();

                    if (isPreferenceScreenTag(tag)) {
                        String myLoc = xml.getAttributeValue(APP_NS, "myLocation");
                        if (myLoc != null && location == null) {
                            location = resolveStringRef(res, myLoc);
                            locationId = resolveResId(myLoc);
                        }
                    } else if (!shouldSkipTag(tag)) {
                        String titleAttr = xml.getAttributeValue(ANDROID_NS, "title");
                        String keyAttr = xml.getAttributeValue(ANDROID_NS, "key");
                        String isVisibleAttr = xml.getAttributeValue(APP_NS, "isPreferenceVisible");
                        String childFragment = xml.getAttributeValue(ANDROID_NS, "fragment");

                        // 只永久排除确定失败项。原生能力会随组件更新改变，查询时按当前设备重新过滤。
                        boolean blocked = Os4FeatureStatus.isExcludedFromIndex(keyAttr);
                        boolean isHidden = blocked || HomeOS4EntryVisibility.isHidden(
                            xmlResId, keyAttr, "false".equals(isVisibleAttr), os4);
                        String modTitle = isHidden || TextUtils.isEmpty(keyAttr) ? null : resolveStringRef(res, titleAttr);

                        // 只跳过明确停用的父入口，保留其他子页面原有的索引规则。
                        if (childFragment != null && !blocked) {
                            int childXml = getXmlResIdFromFragment(childFragment);
                            if (childXml > 0) {
                                String breadcrumb = buildBreadcrumb(parentBreadcrumb, location);
                                scanEntryXml(res, childFragment, childXml, topLevelGroup, breadcrumb, entities);
                            }
                        }

                        if (!TextUtils.isEmpty(modTitle)) {
                            ModEntity mod = new ModEntity();
                            mod.title = modTitle;
                            mod.key = keyAttr;
                            mod.xmlResId = xmlResId;
                            mod.order = order;
                            mod.fragment = fragment;
                            mod.breadcrumbs = buildBreadcrumb(parentBreadcrumb, location);
                            mod.catTitleResId = locationId;
                            mod.groupName = topLevelGroup != null ? topLevelGroup : "";
                            batch.add(mod);
                        }
                        order++;
                    }
                }
                eventType = xml.next();
            }

            if (!batch.isEmpty()) entities.addAll(batch);
        } catch (Throwable t) {
            AndroidLog.e(TAG, "Failed to parse XML: " + xmlResId, t);
        }
    }

    public static List<ModEntity> search(Context context, String keyword) {
        if (TextUtils.isEmpty(keyword)) return List.of();
        String trimmed = keyword.trim();
        if (trimmed.isEmpty()) return List.of();
        ModDao dao = AppDatabase.getInstance(context).modDao();
        String prefix = prefixQuery(trimmed);
        List<ModEntity> results = prefix == null ? dao.searchTitle(trimmed) : dao.search(prefix);
        // 在搜索线程解析设备能力。列表仍会检查旧索引及从其他入口传入的结果。
        // 旧版系统仍按原有索引显示。四代的这五项只有在页面恢复只读说明时才可检索。
        results.removeIf(item -> Os4FeatureStatus.isHidden(item.key)
            // 桌面组件可以单独更新。只对四代新页的反向竖屏复查当前活动，避免保留失效链接。
            || (HomeOS4EntryVisibility.isNewPortraitReverse(item.xmlResId, item.key)
                && (!isHyperOSVersion(4f) || !HomeOS4AdaptationGate.hasPortraitReverseTarget(context)))
            || (HomeOS4EntryVisibility.readOnlyPage(item.key) != 0
                && Os4FeatureStatus.hideReadOnlyEntry(item.key)));
        return results;
    }

    static String prefixQuery(String text) {
        // 中文及带标点的输入按原文匹配。只将普通字词传入全文检索，避免引号或运算符变成查询语法。
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') continue;
            if (!Character.isLetterOrDigit(c) || Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) return null;
        }
        return "\"" + text.replace(" ", "\" \"") + "*\"";
    }

    public static void clearIndex() {
        synchronized (INDEX_LOCK) {
            REGISTERED.clear();
            sGroupMaps = new GroupMaps(Map.of(), Map.of());
        }
    }

    private static Resources getLocaleResources(Context context) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(LanguageHelper.getCurrentLocale(context));
        return context.createConfigurationContext(config).getResources();
    }

    private static int getXmlResIdFromFragment(String fragmentName) {
        try {
            Class<?> clazz = Class.forName(fragmentName);
            Object instance = clazz.getDeclaredConstructor().newInstance();
            Method method = findMethod(clazz, "getPreferenceScreenResId");
            if (method != null) {
                method.setAccessible(true);
                Object result = method.invoke(instance);
                if (result instanceof Integer) return (int) result;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static boolean shouldSkipTag(String tag) {
        return isPreferenceCategoryTag(tag)
            || isLayoutPreferenceTag(tag)
            || isContainerTag(tag);
    }

    private static boolean isPreferenceHeaderTag(String tag) {
        return "header".equals(tag) || isTagOrSubclass(tag, PreferenceHeader.class);
    }

    private static boolean isPreferenceScreenTag(String tag) {
        return isTagOrSubclass(tag, PreferenceScreen.class);
    }

    private static boolean isPreferenceCategoryTag(String tag) {
        return isTagOrSubclass(tag, PreferenceCategory.class);
    }

    private static boolean isLayoutPreferenceTag(String tag) {
        return isTagOrSubclass(tag, LayoutPreference.class);
    }

    private static boolean isContainerTag(String tag) {
        Class<?> tagClass = loadTagClass(tag);
        return tagClass != null && PreferenceGroup.class.isAssignableFrom(tagClass);
    }

    private static boolean isTagOrSubclass(String tag, Class<?> targetClass) {
        if (TextUtils.isEmpty(tag)) {
            return false;
        }
        if (targetClass.getSimpleName().equals(tag) || targetClass.getName().equals(tag)) {
            return true;
        }
        Class<?> tagClass = loadTagClass(tag);
        return tagClass != null && targetClass.isAssignableFrom(tagClass);
    }

    private static Class<?> loadTagClass(String tag) {
        if (TextUtils.isEmpty(tag) || !tag.contains(".")) {
            return null;
        }
        try {
            return Class.forName(tag);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method findMethod(Class<?> clazz, String name) {
        while (clazz != null) {
            try { return clazz.getDeclaredMethod(name); }
            catch (NoSuchMethodException e) { clazz = clazz.getSuperclass(); }
        }
        return null;
    }

    private static String buildBreadcrumb(String parent, String location) {
        if (parent == null && location == null) return "";
        if (parent == null) return location;
        if (location == null) return parent;
        if (parent.equals(location)) return parent;
        return parent + "/" + location;
    }

    private static String resolveStringRef(Resources res, String attr) {
        if (attr == null) return null;
        if (attr.startsWith("@")) {
            try {
                int id = Integer.parseInt(attr.substring(1));
                if (id > 0) return res.getString(id);
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static int resolveResId(String attr) {
        if (attr == null || !attr.startsWith("@")) return 0;
        try {
            int id = Integer.parseInt(attr.substring(1));
            return Math.max(id, 0);
        } catch (NumberFormatException e) { return 0; }
    }
}
