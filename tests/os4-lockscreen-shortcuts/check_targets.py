"""Check the MIUI plugin and Android stock shortcut signatures against local DEX inventories."""
import argparse
import json
from pathlib import Path


def required_field(classes, owner, name, kind):
    match = [f for f in classes[owner]["fields"]
             if f["name"] == name and f["type"] == kind and not f["flags"] & 8]
    if len(match) != 1:
        raise ValueError(f"{owner}.{name} does not match {kind}")


def required_method(classes, owner, name, desc):
    match = [m for m in classes[owner]["methods"]
             if m["name"] == name and m["descriptor"] == desc and m["code_offset"]]
    if len(match) != 1:
        raise ValueError(f"{owner}.{name} does not match {desc}")


def verify(system, aod):
    controller = "com.android.keyguard.shortcut.MiuiShortcutController"
    plugin = "com.miui.keyguard.shortcuts.ShortcutPluginImpl"
    layout = "com.miui.keyguard.shortcuts.controller.ShortcutViewLayoutController"
    move = "com.miui.keyguard.shortcuts.controller.ShortcutMoveController"
    torch = "com.android.systemui.controlcenter.policy.MiuiFlashlightControllerImpl"
    image = "Landroid/widget/ImageView;"
    frame = "Landroid/widget/FrameLayout;"
    required_method(system, controller, "updateShortcutContentViewVisible", "()V")
    required_method(system, controller, "addShortcutViews", f"({frame})V")
    required_method(system, controller, "onPluginUnloaded",
                    "(Lcom/android/systemui/plugins/Plugin;Lcom/android/systemui/plugins/PluginLifecycleManager;)V")
    required_field(system, controller, "miuiShortcutPlugin",
                   "Lcom/android/systemui/plugins/miui/keyguard/MiuiShortcutPlugin;")
    required_method(aod, plugin, "inflateShortcutViews", "()V")
    required_field(aod, plugin, "shortcutViewLayoutController", "L" + layout.replace(".", "/") + ";")
    for side in ("Left", "Right"):
        required_field(aod, layout, "shortcutView" + side, image)
        required_field(aod, layout, "shortcutView" + side + "Layout", frame)
    required_method(aod, layout, "updateShortcutView",
                    "(Lcom/miui/keyguard/shortcuts/data/ShortcutEntity;Landroid/widget/ImageView;Landroid/view/View;)V")
    required_method(aod, layout, "handleOnIconClick", "(Z)V")
    required_method(aod, move, "isTouchOnIcon", "(Landroid/view/View;FF)Z")
    required_field(system, "miui.stub.MiuiStub$SysUIProvider", "mFlashlightController", "Ldagger/Lazy;")
    for name, sig in [("dispatchListeners", "(IZ)V"), ("isEnabled", "()Z"),
                      ("isAvailable", "()Z"), ("setFlashlight", "(Z)V")]:
        required_method(system, torch, name, sig)
    print("PASS: MIUI SystemUI controller, AOD plugin, left and right frames, gesture and flashlight targets")
    fallback = "com.android.systemui.keyguard.ui.view.layout.sections.DefaultShortcutsSection"
    required_method(system, fallback, "bindData", "(Landroidx/constraintlayout/widget/ConstraintLayout;)V")
    for side in ("left", "right"):
        handle = next(f["type"] for f in system[fallback]["fields"] if f["name"] == side + "ShortcutHandle")
        owner = handle[1:-1].replace("/", ".")
        if not any(f["name"] == "$view" for f in system[owner]["fields"]):
            raise ValueError(f"{owner} has no stock shortcut view")
    required_method(system, "com.android.systemui.animation.view.LaunchableImageView", "setVisibility", "(I)V")
    print("PASS: Android stock fallback signatures; runtime binding and actual gestures require device tests")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("system_index", type=Path)
    parser.add_argument("aod_index", type=Path)
    args = parser.parse_args()
    verify(*(json.loads(p.read_text(encoding="utf-8"))["classes"] for p in (args.system_index, args.aod_index)))
