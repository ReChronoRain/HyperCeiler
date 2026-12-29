# SPDX-License-Identifier: AGPL-3.0-or-later
"""用合成行验证查找回调与列表，不执行进程命令，也不触发结束应用操作。"""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
fragment = ROOT / "app/src/main/java/com/sevtinge/hyperceiler/settings/development/DevelopmentKillFragment.java"
src = fragment.read_text(encoding="utf-8")
query = src[src.index("    private ArrayList<String> pidAndPkg("):src.index("    private boolean killPackage(")]
start = src.index('case "prefs_key_development_kill_find_process"')
find = src[start:src.index('case "prefs_key_development_kill_package"', start)]
assert "killPackage(" not in find and "AppsTool" not in find
for key in ("find_process", "package", "app_name"):
    branch = src.split('case "prefs_key_development_kill_' + key + '"')[1].split("case ")[0]
    assert branch.count("pidAndPkg(pkg)") == 1, "每次操作只应查询一次"

harness = r"""
import java.util.ArrayList;
import java.util.List;

class ProcessLookup {
    static class R {
        static class string {
            static final String development_kill_process_header = "进程列表\n";
            static final String development_kill_process_not_found = "未运行 %s";
            static final String development_kill_package_invalid_for_find = "不存在 %s";
        }
    }
    record AppData(String label, String packageName) {}
    interface EditDialogCallback { void onInputReceived(String value); }
    ProcessLookup mShell = this;
    List<AppData> appData = List.of(new AppData("测试App", "org.test.app"));
    int reads;
    String output;
    String input;
    ArrayList<String> rows = new ArrayList<>();
    ProcessLookup add(String command) {
        if (!command.equals("ps -A -o PID,ARGS=CMD | grep -F 'org.test.app'"))
            throw new AssertionError("查询命令与预期不一致");
        reads++;
        return this;
    }
    ProcessLookup over() { return this; }
    void sync() {}
    ArrayList<String> getOutPut() { return rows; }
    String getString(String template, Object... args) { return template.formatted(args); }
    void showInDialog(EditDialogCallback callback) { callback.onInputReceived(input); }
    void showOutDialog(String text) { output = text; }
    void check(String name, String expected, int calls) {
        int before = reads;
        output = null;
        input = name;
        switch ("prefs_key_development_kill_find_process") {
""" + find + r"""
        }
        if (!expected.equals(output) || reads - before != calls)
            throw new AssertionError("显示内容或查询次数错误：" + output);
    }
""" + query + r"""
    public static void main(String[] args) {
        ProcessLookup test = new ProcessLookup();
        test.check("未安装", "不存在 未安装", 0);
        test.check("测试App", "未运行 测试App", 1);
        test.rows.addAll(List.of("    PID CMD", "8 org.test.app2", "9 org.test.app.debug",
            "12 orgXtestXapp", "13 cmd am instrument org.test.app/.Check", "14 grep -F org.test.app",
            "15 other:org.test.app", "oops org.test.app", "27", ""));
        test.check("测试APP", "未运行 测试APP", 1);
        test.rows.add("   42\torg.test.app   参数");
        test.check("测试App", "进程列表\n42       org.test.app\n", 1);
        test.rows.add("  91    org.test.app:worker  ");
        test.check("测试App", "进程列表\n42       org.test.app\n91       org.test.app:worker\n", 1);
        var snapshot = test.pidAndPkg("org.test.app");
        test.rows.clear();
        if (!snapshot.equals(List.of("42       org.test.app", "91       org.test.app:worker")))
            throw new AssertionError("查询结果应不随下一次输出变化");
        test.check("测试App", "未运行 测试App", 1);
        for (String bad : List.of("", "a b", "'a'", "-v")) {
            if (!test.pidAndPkg(bad).isEmpty()) throw new AssertionError();
        }
        if (test.reads != 6) throw new AssertionError("异常的查询次数");
        System.out.println("通过：6 组查找与展示、10 条干扰行、4 个无效包名、输出复用隔离和查询次数");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    java = Path(tmp) / "ProcessLookup.java"
    java.write_text(harness, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", tmp, str(java)], check=True)
    subprocess.run(["java", "-cp", tmp, "ProcessLookup"], check=True)
