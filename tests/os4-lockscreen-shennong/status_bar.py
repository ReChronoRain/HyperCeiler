# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production lock-screen status bar content binding against a synthetic view tree."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile


HERE = Path(__file__).resolve().parent
PACKAGE = "com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen"
RULE = Path("library/libhook/src/main/java", *PACKAGE.split("."), "KeyguardBarContent.java")

STUBS = {
    "Resources.java": """
package android.content.res;
import java.util.HashMap;
import java.util.Map;

public class Resources {
    private final Map<String, Integer> names = new HashMap<>();
    public int register(String name) {
        return names.computeIfAbsent(name, key -> 500 + names.size());
    }
    public void forget(String name) { names.remove(name); }
    public int getIdentifier(String name, String kind, String pkg) {
        if (!"id".equals(kind) || !"com.android.systemui".equals(pkg))
            throw new AssertionError("unexpected resource namespace");
        return names.getOrDefault(name, 0);
    }
}
""",
    "ViewParent.java": """
package android.view;
public interface ViewParent {
    ViewParent getParent();
}
""",
    "ViewTreeObserver.java": """
package android.view;
import java.util.ArrayList;
import java.util.List;

public class ViewTreeObserver {
    public interface OnPreDrawListener { boolean onPreDraw(); }
    private final List<OnPreDrawListener> listeners = new ArrayList<>();
    private boolean alive = true;
    public boolean isAlive() { return alive; }
    public int size() { return listeners.size(); }
    private void requireAlive() {
        if (!alive) throw new IllegalStateException("accessed stale observer");
    }
    public void addOnPreDrawListener(OnPreDrawListener listener) {
        requireAlive();
        listeners.add(listener);
    }
    public void removeOnPreDrawListener(OnPreDrawListener listener) {
        requireAlive();
        listeners.remove(listener);
    }
    public void draw() {
        requireAlive();
        for (var listener : List.copyOf(listeners))
            if (!listener.onPreDraw()) throw new AssertionError("cancelled draw");
    }
    public void kill() { alive = false; listeners.clear(); }
}
""",
    "View.java": """
package android.view;

import android.content.res.Resources;
import java.util.ArrayList;
import java.util.List;

public class View implements ViewParent {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8, NO_ID = -1;
    public interface OnAttachStateChangeListener {
        void onViewAttachedToWindow(View view);
        void onViewDetachedFromWindow(View view);
    }
    private final Resources resources;
    private final int id;
    private final List<View> children = new ArrayList<>();
    private final List<OnAttachStateChangeListener> hooks = new ArrayList<>();
    private View parent;
    private ViewTreeObserver observer = new ViewTreeObserver();
    private boolean attached;
    private int visibility = VISIBLE;
    public int writes;
    public View(Resources resources, String name) {
        this.resources = resources;
        id = resources.register(name);
    }
    public View child(String name) {
        View child = new View(resources, name);
        child.moveTo(this);
        return child;
    }
    public void moveTo(View next) {
        if (parent != null) parent.children.remove(this);
        parent = next;
        if (next != null) next.children.add(this);
    }
    public Resources getResources() { return resources; }
    public int getId() { return id; }
    public ViewParent getParent() { return parent; }
    @SuppressWarnings("unchecked")
    public <T extends View> T findViewById(int target) {
        if (target == id) return (T) this;
        for (var child : children) {
            T result = child.findViewById(target);
            if (result != null) return result;
        }
        return null;
    }
    public int getVisibility() { return visibility; }
    public void setVisibility(int value) { visibility = value; writes++; }
    public boolean isAttachedToWindow() { return parent == null ? attached : parent.isAttachedToWindow(); }
    public boolean isShown() {
        return visibility == VISIBLE && (parent == null ? attached : parent.isShown());
    }
    public ViewTreeObserver getViewTreeObserver() {
        return parent == null ? observer : parent.getViewTreeObserver();
    }
    public int hookCount() { return hooks.size(); }
    public void addOnAttachStateChangeListener(OnAttachStateChangeListener hook) { hooks.add(hook); }
    public void removeOnAttachStateChangeListener(OnAttachStateChangeListener hook) { hooks.remove(hook); }
    public void attach() {
        if (attached) throw new AssertionError("double attach");
        if (!observer.isAlive()) observer = new ViewTreeObserver();
        attached = true;
        for (var hook : List.copyOf(hooks)) hook.onViewAttachedToWindow(this);
    }
    public void detach() {
        if (!attached) throw new AssertionError("double detach");
        for (var hook : List.copyOf(hooks)) hook.onViewDetachedFromWindow(this);
        attached = false;
    }
    public void draw() {
        if (!isAttachedToWindow()) throw new AssertionError("detached draw");
        getViewTreeObserver().draw();
    }
}
""",
}


TEST = """
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen;

import android.content.res.Resources;
import android.view.View;
import static android.view.View.*;

public final class StatusBarTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    // The included system_icons layout receives the ID of its include tag.
    static final class Tree {
        final Resources ids = new Resources();
        final View root;
        final View content, side, prompt, left, right, user, system, icons, battery, privacy, area, chip;
        Tree() { this("keyguard_status_bar"); }
        Tree(String name) {
            root = new View(ids, name);
            content = root.child("keyguard_status_bar_content");
            side = content.child("keyguard_status_bar_left_side");
            prompt = side.child("prompt_container");
            left = side.child("keyguard_left_frame");
            left.child("keyguard_clock");
            right = content.child("status_bar_right_side");
            user = right.child("user_switcher_container");
            system = right.child("system_icons_container");
            icons = system.child("statusIcons");
            privacy = system.child("home_privacy_container");
            battery = system.child("battery");
            area = root.child("privacy_area");
            chip = area.child("privacy_container");
        }
        void untouched() {
            for (var view : new View[]{root, content, side, prompt, right, user, system, privacy, area, chip})
                check(view.writes == 0 && view.getVisibility() == VISIBLE, "modified host or protected view");
        }
        void ordinary(int a, int b, int c) {
            check(left.getVisibility() == a && icons.getVisibility() == b && battery.getVisibility() == c,
                "wrong visibility of left frame, status icons or battery");
        }
        void hidden() {
            ordinary(INVISIBLE, INVISIBLE, INVISIBLE);
            untouched();
        }
        void clean() {
            check(root.hookCount() == 0 && root.getViewTreeObserver().size() == 0, "leaked listener");
        }
        void reject(String reason) {
            root.attach();
            check(KeyguardBarContent.bind(root) == null, reason);
            root.draw();
            untouched();
            clean();
            check(left.writes + icons.writes + battery.writes == 0, "partial override");
        }
    }

    static void invalidTrees() {
        for (var id : new String[]{"keyguard_left_frame", "statusIcons", "battery",
                                  "prompt_container", "home_privacy_container"}) {
            var missing = new Tree();
            missing.ids.forget(id);
            missing.reject("missing ID " + id);
        }
        for (int i = 0; i < 3; i++) {
            var t = new Tree();
            var outside = new View(t.ids, "another_bar");
            new View[]{t.left, t.icons, t.battery}[i].moveTo(outside);
            t.reject("missing target");
        }
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 5; j++) {
                var t = new Tree();
                var target = new View[]{t.left, t.icons, t.battery}[i];
                var protectedView = new View[]{t.prompt, t.privacy, t.area, t.chip, t.user}[j];
                protectedView.moveTo(target.child("wrapper"));
                t.reject("protected descendant " + j + " under target " + i);
            }
        }
        var wrong = new Tree();
        wrong.battery.moveTo(wrong.side);
        wrong.reject("battery outside system icons");
        var orphan = new Tree();
        orphan.left.moveTo(orphan.root);
        orphan.reject("missing left side parent");
    }

    static void lifecycle(boolean attached) {
        var t = new Tree(attached ? "keyguard_status_bar" : "keyguard_header");
        var external = new View(t.ids, "ordinary_status_bar");
        var otherIcons = external.child("statusIcons");
        var otherBattery = external.child("battery");
        external.attach();
        if (attached) t.root.attach();
        var binding = KeyguardBarContent.bind(t.root);
        check(binding != null, "valid hierarchy rejected");
        if (!attached) {
            t.ordinary(VISIBLE, VISIBLE, VISIBLE);
            check(t.root.getViewTreeObserver().size() == 0, "observing before attach");
            t.root.attach();
        }
        t.hidden();
        t.root.draw();
        t.hidden();
        check(t.root.hookCount() == 1 && t.root.getViewTreeObserver().size() == 1, "binding count");
        int writes = t.left.writes + t.icons.writes + t.battery.writes;
        for (int i = 0; i < 10; i++) t.root.draw();
        check(writes == t.left.writes + t.icons.writes + t.battery.writes, "redundant writes on stable frames");

        t.left.setVisibility(VISIBLE);
        t.root.draw();
        t.hidden();
        t.icons.setVisibility(VISIBLE);
        t.battery.setVisibility(VISIBLE);
        t.root.draw();
        t.hidden();
        var observer = t.root.getViewTreeObserver();
        t.root.detach();
        t.ordinary(VISIBLE, VISIBLE, VISIBLE);
        check(observer.size() == 0, "listener retained after detach");
        observer.kill();
        t.left.setVisibility(VISIBLE);
        t.root.attach();
        t.root.draw();
        t.hidden();
        check(t.root.getViewTreeObserver().size() == 1, "reattach listener count");
        check(otherIcons.writes == 0 && otherBattery.writes == 0, "ordinary status bar touched");

        t.battery.setVisibility(GONE);
        t.root.draw();
        t.ordinary(INVISIBLE, INVISIBLE, GONE);
        binding.dispose();
        binding.dispose();
        t.clean();
        t.untouched();
        t.ordinary(VISIBLE, VISIBLE, GONE);
        t.left.setVisibility(VISIBLE);
        t.root.draw();
        check(t.left.getVisibility() == VISIBLE && t.battery.getVisibility() == GONE, "disposed override");
    }

    static void existingVisibility() {
        var t = new Tree();
        t.root.attach();
        t.left.setVisibility(GONE);
        t.icons.setVisibility(INVISIBLE);
        var binding = KeyguardBarContent.bind(t.root);
        check(binding != null, "existing visibility");
        t.root.draw();
        t.ordinary(GONE, INVISIBLE, INVISIBLE);
        check(t.left.writes == 1 && t.icons.writes == 1, "rewrote system state");
        binding.dispose();
        t.clean();
        t.untouched();
        t.ordinary(GONE, INVISIBLE, VISIBLE);
    }

    static void hiddenHeader() {
        var t = new Tree();
        t.root.setVisibility(INVISIBLE);
        t.root.attach();
        var binding = KeyguardBarContent.bind(t.root);
        check(binding != null, "hidden header binding");
        t.root.draw();
        t.ordinary(VISIBLE, VISIBLE, VISIBLE);
        t.root.setVisibility(VISIBLE);
        t.root.draw();
        t.ordinary(INVISIBLE, INVISIBLE, INVISIBLE);
        t.icons.setVisibility(GONE);
        t.root.draw();
        t.icons.setVisibility(INVISIBLE);
        t.root.draw();
        t.root.getViewTreeObserver().kill();
        binding.dispose();
        t.ordinary(VISIBLE, INVISIBLE, VISIBLE);
        t.clean();
    }

    static void movedIndicator() {
        // Simulate a host layout change both before and after an animation writes VISIBLE.
        for (boolean redraw : new boolean[]{false, true}) {
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 5; j++) {
                    var t = new Tree();
                    t.root.attach();
                    var binding = KeyguardBarContent.bind(t.root);
                    check(binding != null, "initial binding");
                    t.hidden();
                    var target = new View[]{t.left, t.icons, t.battery}[i];
                    var indicator = new View[]{t.prompt, t.privacy, t.area, t.chip, t.user}[j];
                    indicator.moveTo(target.child("wrapper"));
                    if (redraw) target.setVisibility(VISIBLE);
                    t.root.draw();
                    check(indicator.isShown(), "concealed reparented indicator " + j + " under " + i);
                    t.ordinary(VISIBLE, VISIBLE, VISIBLE);
                    t.untouched();
                    t.clean();
                    binding.dispose();
                }
            }
        }
    }

    static void movedAncestor() {
        var t = new Tree();
        var wrapper = t.area.child("inner_container");
        t.chip.moveTo(wrapper);
        t.root.attach();
        var binding = KeyguardBarContent.bind(t.root);
        check(binding != null, "wrapped privacy indicator");
        t.hidden();
        // Only an ancestor changes parent. Checking the immediate child alone misses this.
        wrapper.moveTo(t.left);
        t.root.draw();
        check(t.chip.isShown(), "privacy indicator lost after ancestor move");
        t.ordinary(VISIBLE, VISIBLE, VISIBLE);
        t.untouched();
        t.clean();
        binding.dispose();
    }

    static void movedTarget() {
        var t = new Tree();
        var outside = new View(t.ids, "ordinary_status_bar");
        outside.attach();
        t.root.attach();
        var binding = KeyguardBarContent.bind(t.root);
        check(binding != null, "initial binding");
        t.hidden();
        t.icons.moveTo(outside);
        t.icons.setVisibility(VISIBLE);
        t.battery.moveTo(outside);
        int writes = t.icons.writes + t.battery.writes;
        t.root.draw();
        t.clean();
        binding.dispose();
        check(t.icons.writes + t.battery.writes == writes, "modified reparented target");
        t.untouched();
        t.clean();
    }

    static void recreate() {
        var old = new Tree();
        old.root.attach();
        var a = KeyguardBarContent.bind(old.root);
        check(a != null, "initial binding");
        old.root.draw();
        old.hidden();
        old.root.detach();
        a.dispose();
        old.clean();
        var fresh = new Tree();
        var b = KeyguardBarContent.bind(fresh.root);
        check(b != null, "replacement binding");
        fresh.root.attach();
        fresh.root.draw();
        fresh.hidden();
        old.left.setVisibility(VISIBLE);
        old.root.attach();
        old.root.draw();
        check(old.left.getVisibility() == VISIBLE, "old instance reclaimed");
        old.clean();
        b.dispose();
        fresh.clean();
    }

    public static void main(String[] args) {
        lifecycle(false);
        lifecycle(true);
        existingVisibility();
        hiddenHeader();
        movedIndicator();
        movedAncestor();
        movedTarget();
        recreate();
        invalidTrees();
        System.out.println("PASS KeyguardBarContent JVM hierarchy, privacy, redraw, recreation and disposal");
    }
}
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=HERE.parents[1],
                        help="Repository root or path to KeyguardBarContent.java")
    location = parser.parse_args().source.resolve()
    source = location / RULE if location.is_dir() else location
    if not source.is_file() or source.name != RULE.name:
        parser.error(f"missing {RULE.name}: {source}")
    with tempfile.TemporaryDirectory(prefix="keyguard-", dir=HERE) as work:
        tmp = Path(work)
        fixtures = []
        for name, code in {**STUBS, "StatusBarTest.java": TEST}.items():
            fixture = tmp / name
            fixture.write_text(code, encoding="utf8")
            fixtures.append(fixture)
        subprocess.run([os.environ.get("JAVAC", "javac"), "-J-XX:-UsePerfData",
                        f"-J-Djava.io.tmpdir={tmp}", "--release", "17", "-encoding", "UTF-8",
                        "-proc:none", "-classpath", tmp, "-d", tmp, source, *fixtures],
                       cwd=tmp, check=True)
        subprocess.run([os.environ.get("JAVA", "java"), "-XX:-UsePerfData", f"-Djava.io.tmpdir={tmp}",
                        "-ea", "-cp", tmp, f"{PACKAGE}.StatusBarTest"], cwd=tmp, check=True)


if __name__ == "__main__":
    main()
