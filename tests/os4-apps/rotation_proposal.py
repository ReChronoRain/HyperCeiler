# SPDX-License-Identifier: AGPL-3.0-or-later
"""检查旋转建议的档位、显示方向和一次读取的一致性。"""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from xml.etree import ElementTree as ET

root = Path(__file__).resolve().parents[2] / "library"
res = root / "core/src/main/res"
package = "com.sevtinge.hyperceiler.libhook.rules.systemui.navigation"
source = root / "libhook/src/main/java" / package.replace(".", "/") / "RotationProposal.java"
key = "system_framework_other_rotation_button"


def arrays():
    page = ET.parse(res / "xml/system_ui_navigation.xml")
    options = next(e for e in page.iter() if "prefs_key_" + key + "_int" in e.attrib.values())
    data = ET.parse(res / "values/arrays_app.xml")
    for kind in ("mode", "values"):
        name = key + "_" + kind
        assert "@array/" + name in options.attrib.values()
        values = [e.text for e in data.findall(f".//string-array[@name='{name}']/item")]
        assert len(values) == 3
        if kind == "values":
            assert values == ["0", "1", "2"]


test = """
public class Check {
    static void require(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        require(RotationProposal.current(new android.view.View(null)) == -1);
        for (int i = -1; i <= 4; i++) {
            int r = i;
            int actual = RotationProposal.current(new android.view.View(() -> r));
            require(actual == (i >= 0 && i <= 3 ? i : -1));
        }
        for (String bad : new String[]{null, "", ",true", "1", "10,true", "4,true", "-1,false",
            "2,untrue", "2,true,", "2,,true", "2,1", "3,", "a,true"}) {
            require(RotationProposal.read(() -> bad) == RotationProposal.HIDDEN);
        }
        int[] reads = {0};
        for (int i = 0; i < 10000; i++) {
            int angle = i % 4;
            boolean show = (i & 4) != 0;
            String input = " " + angle + " , " + show + " ";
            int prior = reads[0];
            RotationProposal result = RotationProposal.read(() ->
                ++reads[0] == prior + 1 ? input : "0,false");
            require(result.rotation == angle && result.show == show && reads[0] == prior + 1);
        }
        System.out.println("四向、无显示设备、无效建议均通过，一万次通知读取次数为 " + reads[0]);
    }
}
"""


def check():
    arrays()
    with TemporaryDirectory() as directory:
        folder = Path(directory)
        stubs = {
            "Surface": "class Surface {public static final int ROTATION_0=0, ROTATION_270=3;}",
            "Display": "interface Display {int getRotation();}",
            "View": "record View(Display getDisplay) {}",
        }
        for name, body in stubs.items():
            (folder / (name + ".java")).write_text("package android.view; public " + body, "utf8")
        (folder / "Check.java").write_text(f"package {package};\n" + test, "utf8")
        run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", folder, source,
             *folder.glob("*.java")], check=True)
        run(["java", "-cp", folder, package + ".Check"], check=True)


if __name__ == "__main__":
    check()
