// SPDX-License-Identifier: AGPL-3.0-or-later
package org.hyperceiler.tests.pages;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowManager;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import org.xmlpull.v1.XmlPullParser;

/**
 * Same-signature debug instrumentation. Uses only the target's own settings screens.
 * Never clicks a preference or saves preference values in the report.
 */
public final class Pages extends Instrumentation {
    private static final String APP = "com.sevtinge.hyperceiler";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String AUTO = "http://schemas.android.com/apk/res-auto";
    private static final String DASHBOARD = APP + ".dashboard.DashboardFragment";
    private static final String BASE = APP + ".common.utils.PrefsBridge";
    private final Map<String, String> paths = new LinkedHashMap<>();
    private final Set<String> known = new TreeSet<>();
    private Bundle options;
    private Resources res;
    private Activity host;
    private ClassLoader loader;
    private Object target;
    private String error;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        options = args == null ? new Bundle() : args;
        start();
    }

    private void emit(String text) {
        Bundle report = new Bundle();
        report.putString("row", text);
        sendStatus(0, report);
    }

    private String reason(Throwable t) {
        while (t instanceof InvocationTargetException && t.getCause()!=null) t = t.getCause();
        return t.getClass().getSimpleName() + (t.getStackTrace().length > 0 ? "@" + t.getStackTrace()[0] : "");
    }

    private Object call(Object obj, String method) throws Exception {
        return obj.getClass().getMethod(method).invoke(obj);
    }

    private int resource(String name) {
        return res.getIdentifier(name, "xml", APP);
    }

    // Walk the headers and child routes in this APK, including XML-only destinations.
    private void visit(int id, String fragment) {
        if (id == 0) return;
        String page = res.getResourceEntryName(id);
        if (paths.putIfAbsent(page, fragment) != null) return;
        try (XmlResourceParser x = res.getXml(id)) {
            while (x.next() != XmlPullParser.END_DOCUMENT) {
                if (x.getEventType() != XmlPullParser.START_TAG) continue;
                String key = x.getAttributeValue(ANDROID, "key");
                if (key == null) key = x.getAttributeValue(AUTO, "key");
                if (key != null && key.startsWith("prefs_key_")) known.add(key);
                String dest = x.getAttributeValue(ANDROID, "fragment");
                int next = x.getAttributeResourceValue(AUTO, "inflatedXml", 0);
                if (dest == null && next == 0) continue;
                if (dest == null) dest = DASHBOARD;
                if (!dest.startsWith(APP+".hooker.") && !dest.equals(DASHBOARD)) continue;
                if (next == 0) {
                    try {
                        Object f = loader.loadClass(dest).getDeclaredConstructor().newInstance();
                        next = (int) call(f, "getPreferenceScreenResId");
                    } catch (Throwable t) {
                        emit("route\t"+page+"\t"+dest+"\t"+reason(t));
                        continue;
                    }
                }
                if (next!=0) visit(next,dest);
            }
        } catch (Throwable t) {
            emit("xml-error\t"+page+"\t"+reason(t));
        }
    }

    private void describe(Object pref, boolean parent, StringBuilder lines) throws Exception {
        String key = (String) call(pref, "getKey");
        boolean shown = parent && (boolean) call(pref, "isVisible");
        if (key!=null && key.startsWith("prefs_key_")) {
            String status = !shown ? "hidden" : !(boolean)call(pref,"isEnabled") ? "disabled" :
                !(boolean)call(pref,"isSelectable") ? "display" : "selectable";
            lines.append('\t').append(key).append('=').append(status);
        }
        if (loader.loadClass("androidx.preference.PreferenceGroup").isInstance(pref)) {
            int size = (int) call(pref,"getPreferenceCount");
            for (int i=0; i<size; i++) {
                Object child = pref.getClass().getMethod("getPreference",int.class).invoke(pref,i);
                describe(child,shown,lines);
            }
        }
    }

    private void inspect(String page, String dest) {
        error=null;
        target=null;
        runOnMainSync(()->{
            try {
                Object f=loader.loadClass(dest).getDeclaredConstructor().newInstance();
                Bundle args=new Bundle();
                args.putInt(":settings:fragment_resId", resource(page));
                f.getClass().getMethod("setArguments",Bundle.class).invoke(f,args);
                host.getClass().getMethod("setFragment",loader.loadClass("androidx.fragment.app.Fragment")).invoke(host,f);
                target=f;
            } catch(Throwable t) {error=reason(t);}
        });
        if (error==null) {
            SystemClock.sleep(Long.parseLong(options.getString("delay","180")));
            waitForIdleSync();
            StringBuilder lines=new StringBuilder("page\t"+page+"\t"+dest);
            runOnMainSync(()->{
                try {
                    Object screen=call(target,"getPreferenceScreen");
                    int actual=(int)call(target,"getPreferenceScreenResId");
                    if (screen==null || actual!=resource(page)) {
                        error="different-or-empty-screen";
                        return;
                    }
                    describe(screen,true,lines);
                } catch(Throwable t) {error=reason(t);}
            });
            if (error==null) emit(lines.toString());
        }
        if (error!=null) emit("error\t"+page+"\t"+error);
    }

    @SuppressWarnings("unchecked")
    private Map<String,?> prefs() throws Exception {
        return new HashMap<>((Map<String,?>)loader.loadClass(BASE).getMethod("getAll").invoke(null));
    }

    @Override public void onStart() {
        int result=Activity.RESULT_CANCELED;
        try {
            loader=getTargetContext().getClassLoader();
            res=getTargetContext().getResources();
            String filter=options.getString("pages","all");
            Set<String> pages=new HashSet<>(Arrays.asList(filter.split(",")));
            Map<String,?> before=prefs();
            runOnMainSync(()-> visit(resource("settings_header"), "headers"));
            paths.remove("settings_header");
            emit("index\t"+paths.size()+"\t"+known.size()+"\t"+String.join(",",paths.keySet()));
            if (!filter.equals("index")) {
                // The host is started by the test driver. OS4 may defer a start from
                // background instrumentation, so never block on startActivitySync.
                ActivityMonitor monitor=addMonitor(APP+".dashboard.SubSettings",null,false);
                emit("ready");
                host=waitForMonitorWithTimeout(monitor,15000);
                if (host==null) throw new IllegalStateException("Settings host did not open");
                runOnMainSync(()->host.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
                for (Map.Entry<String,String> item:paths.entrySet()) {
                    if (!filter.equals("all") && !pages.contains(item.getKey())) continue;
                    inspect(item.getKey(), item.getValue());
                }
                runOnMainSync(()->host.finish());
                waitForIdleSync();
                // Some pages persist XML defaults or remove unsupported values merely
                // on entry. Restore only the changed settings keys after the audit.
                SystemClock.sleep(300);
                Map<String,?> after=prefs();
                Class<?> bridge=loader.loadClass(BASE);
                for (String k:known) {
                    if (Objects.equals(before.get(k),after.get(k))) continue;
                    if (before.containsKey(k)) {
                        bridge.getMethod("putByApp",String.class,Object.class).invoke(null,k,before.get(k));
                    } else {
                        bridge.getMethod("removeByApp",String.class).invoke(null,k);
                    }
                    emit("changed\t"+k+"\t"+(before.containsKey(k) ? "existing" : "default"));
                }
                Map<String,?> restored=prefs();
                for (String k:known)
                    if (!Objects.equals(before.get(k),restored.get(k))) emit("not-restored\t"+k);
            }
            result=Activity.RESULT_OK;
        } catch(Throwable t) {
            emit("fatal\t"+reason(t));
        } finally {
            finish(result,new Bundle());
        }
    }
}
