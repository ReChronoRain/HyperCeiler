#!/bin/sh
# SPDX-License-Identifier: AGPL-3.0-or-later
# 使用 JDK 17 对生产规则执行菜单顺序、签名、版本及延迟初始化测试。
set -eu

root=$(dirname "$0")/../..
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cat > "$work/owner" <<'JAVA'
package pt;
public class a {
    static { if (System.nanoTime()!=0) throw new AssertionError("查找阶段不应初始化类"); }
    public static boolean i(){return true;}
    static boolean j(qc.b image){return true;}
    static boolean a(qc.b image){return true;}
    static boolean d(qc.b image){return true;}
    static boolean f(qc.b image){return true;}
    static boolean e(){return true;}
    static boolean c(){return true;}
    static boolean b(){return true;}
    static boolean h(){return true;}
}
JAVA
cat > "$work/Test.java" <<'JAVA'
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor;
import java.util.List;
class Test {
    public static void main(String[] args) {
        var loader = Test.class.getClassLoader();
        if (PhotoFrameTargets.resolve(210994335, loader) != null) throw new AssertionError();
        var selected = PhotoFrameTargets.resolve(210994334, loader);
        if ((selected != null) != Boolean.parseBoolean(args[0])) throw new AssertionError();
        if (selected == null) return;
        if (!selected.leica.getName().equals("b") || !selected.poco.getName().equals("c") ||
            !selected.redmi.getName().equals("e")) throw new AssertionError();
        if (!selected.common.stream().map(m -> m.getName()).toList().equals(List.of("a","d","f","j")))
            throw new AssertionError();
    }
}
JAVA
echo 'package qc; public class b {}' > "$work/b.java"

check_variant() {
    sed "$1" "$work/owner" > "$work/a.java"
    javac --release 17 -encoding UTF-8 -d "$work" \
        "$root/library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/mediaeditor/PhotoFrameTargets.java" \
        "$work/a.java" "$work/b.java" "$work/Test.java"
    java -cp "$work" com.sevtinge.hyperceiler.libhook.rules.mediaeditor.Test "$2"
}

check_variant '' true
check_variant 's/static boolean e/boolean e/' false
check_variant 's/i(){return true;}/k(){return true;}/' false
check_variant 's/j(qc.b/j(Object/' false
check_variant 's/boolean b(){return true;/int b(){return 0;/' false
echo '通过画框分类与签名回归，覆盖版本不符、方法顺序变化、非静态、缺失方法、参数和返回类型变化。'
