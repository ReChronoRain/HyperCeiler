# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the fragment's process lookup with synthetic ps rows. No device or shell access."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
src = (ROOT / "app/src/main/java/com/sevtinge/hyperceiler/settings/development/DevelopmentKillFragment.java").read_text(encoding="utf-8")
method = src[src.index("    private ArrayList<String> pidAndPkg("):src.index("    private String listToString(")]
assert src.count("pidAndPkg(pkg)") == 3
find = src.split('case "prefs_key_development_kill_find_process"')[1].split("case ")[0]
assert "processes.isEmpty()" in find and "development_kill_process_not_found" in find
harness = r"""
import java.util.ArrayList;
import java.util.List;
class ProcessLookup {
    ProcessLookup mShell = this;
    int reads;
    ArrayList<String> rows = new ArrayList<>();
    ProcessLookup add(String s) {
        if (!s.equals("ps -A -o PID,ARGS=CMD | grep -F 'org.test.app'")) throw new AssertionError();
        reads++;
        return this;
    }
    ProcessLookup over() { return this; }
    void sync() {}
    ArrayList<String> getOutPut() { return rows; }
""" + method + r"""
    public static void main(String[] args) {
        ProcessLookup test = new ProcessLookup();
        String name = "org.test.app";
        test.rows.addAll(List.of("    PID CMD", "8 org.test.app2", "9 org.test.app.debug",
            "12 orgXtestXapp", "13 cmd am instrument org.test.app/.Check", "14 grep -F org.test.app",
            "15 other:org.test.app", "oops org.test.app", "27", ""));
        if (!test.pidAndPkg(name).isEmpty()) throw new AssertionError();
        test.rows.add("   42\torg.test.app   unused");
        test.rows.add("  91    org.test.app:worker  ");
        var snapshot = test.pidAndPkg(name);
        test.rows.clear();
        if (!snapshot.equals(List.of("42       org.test.app", "91       org.test.app:worker")))
            throw new AssertionError(snapshot);
        for (String bad : List.of("", "a b", "'a'", "-v")) {
            if (!test.pidAndPkg(bad).isEmpty()) throw new AssertionError();
        }
        if (test.reads != 2) throw new AssertionError();
        System.out.println("PASS OS4 process lookup: main, child, idle, arguments, malformed and snapshot isolation");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    java = Path(tmp) / "ProcessLookup.java"
    java.write_text(harness, encoding="utf-8")
    subprocess.run(["java", str(java)], check=True)
