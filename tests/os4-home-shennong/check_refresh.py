"""Compile production provider and endpoint with the last upstream JVM fixtures before their deletion."""
from pathlib import Path
import io
import subprocess
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
LIB = ROOT / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook"
STUB_REV = "56ab745524d596f6d2221d071a15c34ed806f31e"

with tempfile.TemporaryDirectory() as temp:
    target = Path(temp)
    stubs = subprocess.check_output(["git", "archive", "--format=zip", STUB_REV,
        "tests/home-layout-native/stubs", "tests/home-dock-window/stubs/android/os"], cwd=ROOT)
    with zipfile.ZipFile(io.BytesIO(stubs)) as archive:
        archive.extractall(target)
    sources = [*target.rglob("*.java"), LIB / "provider/HomeLayoutPrefsSnapshot.java",
               LIB / "provider/HomeGesturePrefsSnapshot.java", LIB / "provider/HomeRecentsHapticPrefs.java",
               LIB / "base/FrameworkHookGate.java", LIB / "rules/home/dock/HomeLayoutNativeEndpointOS4.java",
               LIB / "rules/home/dock/HomeLayoutWire.java",
               HERE / "MediumFolderRefreshTest.java", HERE / "LayoutPublicationTest.java"]
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", target, *sources], check=True)
    for test in ("MediumFolderRefreshTest", "LayoutPublicationTest"):
        subprocess.run(["java", "-cp", target,
            "com.sevtinge.hyperceiler.libhook.rules.home.dock." + test], check=True, timeout=30)
