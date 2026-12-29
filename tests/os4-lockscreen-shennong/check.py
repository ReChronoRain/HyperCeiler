"""Verify OEM DEX signatures, then run the real charging rule against JVM stand-ins."""
import json, os, re, subprocess, sys, tempfile
from pathlib import Path
root = Path(__file__).resolve().parents[2]
tests = Path(__file__).resolve().parent
src = root / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/lockscreen"
d = json.loads(Path(sys.argv[1]).read_text(encoding="utf8"))["classes"]
count = 0
def match(owner, kind, name, sig):
    global count
    c = d["com.android.systemui." + owner]
    found = [m for m in c[kind] if m["name"] == name and m.get("descriptor", m.get("type")) == sig]
    if len(found) != 1:
        raise ValueError((owner, name, sig, found))
    count += 1
key = "statusbar.KeyguardIndicationController"
match(key, "methods", "updateDeviceEntryIndication", "(Z)V")
for f in ["mPowerPluggedIn", "mVisible", "mDozing", "mPowerCharged", "mBatteryDefender"]:
    match(key, "fields", f, "Z")
match(key, "fields", "mBatteryLevel", "I")
match(key, "fields", "mRotateTextViewController", "Lcom/android/systemui/keyguard/KeyguardIndicationRotateTextViewController;")
match(key, "fields", "mLockScreenIndicationView", "Lcom/android/systemui/statusbar/phone/KeyguardIndicationTextView;")
match("keyguard.KeyguardIndicationRotateTextViewController", "methods", "updateIndication", "(ILcom/android/systemui/keyguard/KeyguardIndication;Z)V")
match("keyguard.KeyguardIndication", "fields", "mMessage", "Ljava/lang/CharSequence;")
match("keyguard.KeyguardIndication", "fields", "mOnClickListener", "Landroid/view/View$OnClickListener;")
section = "keyguard.ui.view.layout.sections.DefaultShortcutsSection"
match(section, "methods", "bindData", "(Landroidx/constraintlayout/widget/ConstraintLayout;)V")
for side in ("left", "right"):
    match(section, "fields", side + "ShortcutHandle", "Lcom/android/systemui/keyguard/ui/binder/KeyguardQuickAffordanceViewBinder$bind$1;")
match("keyguard.ui.binder.KeyguardQuickAffordanceViewBinder$bind$1", "fields", "$view", "Lcom/android/systemui/animation/view/LaunchableImageView;")
match("animation.view.LaunchableImageView", "methods", "setVisibility", "(I)V")
match("common.ui.binder.IconViewBinder", "methods", "bind", "(Lcom/android/systemui/common/shared/model/Icon;Landroid/widget/ImageView;)V")
for m,sig in [("dispatchListeners","(IZ)V"),("isEnabled","()Z"),("isAvailable","()Z"),("setFlashlight","(Z)V")]:
    match("controlcenter.policy.MiuiFlashlightControllerImpl", "methods", m, sig)
print("PASS",count,"SystemUI member signatures (static only)")
with tempfile.TemporaryDirectory() as tmp:
    jar = Path(tmp) / "charge.jar"
    fixtures = (tests / "charge-fixtures.txt").read_text(encoding="utf-8")
    for i, body in enumerate(re.split(r"(?m)(?=^package )", fixtures)):
        if body.strip():
            (Path(tmp) / f"Fixture{i}.kt").write_text(body, encoding="utf-8")
    subprocess.run([os.environ.get("KOTLINC","kotlinc"), src / "ChargeReadingOS4.kt",
                    src / "ChargingInfoOS4.kt", tests / "ChargeReadingTest.kt",
                    tests / "ChargingInfoTest.kt", *Path(tmp).glob("*.kt"),
                    "-include-runtime","-d",jar],check=True)
    subprocess.run(["java","-jar",jar],check=True)
