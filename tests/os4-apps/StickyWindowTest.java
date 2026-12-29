// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemframework.freeform;

import android.app.ActivityOptions;
import android.content.Intent;
import android.graphics.Rect;
import android.util.MiuiMultiWindowAdapter;
import com.android.server.wm.*;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public final class StickyWindowTest {
    private static int checks;
    private static void check(boolean value) {
        ++checks;
        if (!value) throw new AssertionError("failed check " + checks);
    }

    public static void main(String[] args) {
        StickyFloatingWindows hook = new StickyFloatingWindows();
        hook.init();
        ActivityTaskManagerService service = new ActivityTaskManagerService();
        RootWindowContainer root = new RootWindowContainer();
        root.mService = service;
        BaseHook.run("ActivityTaskManagerService.onSystemReady", false, new HookParam(service));
        var screen = new MiuiFreeformServiceImpl();
        var old = new ActivityStarterInjector();
        String modern = "MiuiFreeformServiceImpl.modifyLaunchActivityOptionIfNeed";
        String legacy = "ActivityStarterInjector.modifyLaunchActivityOptionIfNeed";
        check(BaseHook.hooks.containsKey(modern) && BaseHook.hooks.containsKey(legacy));
        check(!BaseHook.hooks.containsKey("MiuiFreeFormManagerService.dispatchFreeFormStackModeChanged#int"));
        String valid = "org.notes:0.7:1 2 301 602";
        for (String bad : new String[] {"bad", "bad.app:NaN:-", "bad.app:Infinity:0 0 1 1",
                "bad.app:0.5:10 10 5 5", "bad.app:0:-:more", "com.miui.home:0:-",
                "com.miui.securitycenter:0:-", "bad.app:0.5:1 1 2 999999999999999",
                "bad.app:1.0:1 1 2 99999", "bad.app:0.0:xyz", "bad.app:2.0:-", "bad.app:0.5:1 1 1 2"}) {
            hook.unserializeFwApps(bad + "|" + valid);
            check(valid.equals(hook.serializeFwApps()));
        }
        hook.unserializeFwApps(".".repeat(40000));
        check(hook.serializeFwApps().isEmpty());
        hook.unserializeFwApps(valid);
        Intent notes = new Intent("org.notes");
        ActivityOptions original = new ActivityOptions();
        original.flags = 4;
        HookParam p = new HookParam(screen, root, original, notes);
        BaseHook.run(modern, true, p);
        ActivityOptions result = (ActivityOptions) p.args[1];
        check(result != original && original.mode == 0 && original.flags == 4);
        check(result.mode == 5 && result.flags == 6 && result.scale == 0.7f);
        check(result.bounds.flattenToString().equals("1 2 301 602"));
        result.bounds.right = 99;
        check(valid.equals(hook.serializeFwApps()));
        // Rejecting a requested mode is the ROM's decision. No after hook reverses it.
        result.mode = 0;
        BaseHook.run(modern, false, p);
        check(result.mode == 0);

        for (Object destination : new Object[]{null, new Intent(null), new Intent("untracked.app"), 42}) {
            p = new HookParam(screen, root, original, destination);
            BaseHook.run(modern, true, p);
            check(p.args[1] == original);
        }
        for (Object source : new Object[]{null, new ActivityRecord(null), new ActivityRecord(notes),
                new ActivityRecord(new Intent(null))}) {
            p = new HookParam(old, service, null, original, null, null, notes, null, source);
            BaseHook.run(legacy, true, p);
            check(p.args[2] == original);
        }
        p = new HookParam(old, service, null, original, null, null, notes, null, root.top);
        BaseHook.run(legacy, true, p);
        check(((ActivityOptions) p.args[2]).mode == 5);
        root.top.intent = notes;
        p = new HookParam(screen, root, null, notes);
        BaseHook.run(modern, true, p);
        check(p.args[1] == null);
        root.top.intent = new Intent("com.miui.home");

        MiuiMultiWindowAdapter.restricted.add("org.notes");
        BaseHook.run(modern, true, p);
        check(p.args[1] == null && MiuiMultiWindowAdapter.restricted.contains("org.notes"));
        MiuiMultiWindowAdapter.restricted.clear();
        MiuiMultiWindowAdapter.START_FROM_FREEFORM_BLACK_LIST_ACTIVITY.add("org.notes/.Main");
        BaseHook.run(modern, true, p);
        check(p.args[1] == null);
        MiuiMultiWindowAdapter.START_FROM_FREEFORM_BLACK_LIST_ACTIVITY.clear();
        root.mService = null;
        BaseHook.run(modern, true, p);
        check(p.args[1] == null);
        root.mService = service;
        p.failure = true;
        BaseHook.run(modern, true, p);
        check(p.args[1] == null);
        p.failure = false;
        BaseHook.run(modern, true, p);
        check(((ActivityOptions) p.args[1]).mode == 5);

        p = new HookParam(screen, root, original, notes);
        original.mode = 1;
        BaseHook.run(modern, true, p);
        check(p.args[1] == original);
        original.mode = 0;
        ActivityOptions.rejectScale = true;
        BaseHook.run(modern, true, p);
        check(p.args[1] == original && original.mode == 0 && original.bounds == null);
        ActivityOptions.rejectScale = false;

        var supervisor = new ActivityTaskSupervisor();
        supervisor.mRootWindowContainer = root;
        supervisor.mService = service;
        var safe = new SafeActivityOptions(original, 987, 10005);
        String recent = "ActivityTaskSupervisor.startActivityFromRecents";
        p = new HookParam(supervisor, 0, 0, 23, safe);
        safe.mCallerOptions = original;
        BaseHook.run(recent, true, p);
        check(p.args[3] == safe);
        safe.mCallerOptions = null;
        BaseHook.run(recent, true, p);
        var copied = (SafeActivityOptions) p.args[3];
        check(safe != copied && safe.mOriginalOptions == original);
        check(copied.mOriginalCallingPid == 987 && copied.mOriginalCallingUid == 10005);
        check(copied.mOriginalOptions.mode == 5);

        var manager = new MiuiFreeFormManagerService();
        var stack = manager.stack;
        hook.unserializeFwApps(null);
        BaseHook.run("MiuiFreeFormManagerService.dispatchFreeFormStackModeChanged", false,
            new HookParam(manager, 0, stack));
        check(hook.serializeFwApps().equals("org.notes:0.0:-"));
        BaseHook.run("MiuiFreeFormManagerService.onActivityStackConfigurationChanged", false,
            new HookParam(manager, stack.mTask, 0, 5));
        check(hook.serializeFwApps().equals(valid));
        stack.mTask.mode = 1;
        BaseHook.run("MiuiFreeFormManagerService.onActivityStackConfigurationChanged", false,
            new HookParam(manager, stack.mTask, 5, 1));
        check(hook.serializeFwApps().isEmpty());
        System.out.println("PASS: " + checks + " sticky window checks (3/8 args, recents, saved state, OEM veto)");
    }
}
