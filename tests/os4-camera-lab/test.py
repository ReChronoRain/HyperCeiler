# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run with Python 3 and JDK 17+. Exercises the production target selector."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
pkg = 'com.sevtinge.hyperceiler.libhook.rules.camera'
target = root / 'library/libhook/src/main/java' / pkg.replace('.', '/') / 'LabOptionsTarget.java'

with tempfile.TemporaryDirectory() as tmp:
    work = Path(tmp)
    stubs = {
        'android.os.Bundle': '',
        'com.android.camera.CameraPreferenceActivity':
            'public void As(android.os.Bundle b) {} public void yq(android.os.Bundle b) {}',
        'Vr.g': 'public static boolean c(String key, boolean value) { return value; }',
        'ur.g': 'public static boolean c(String key, boolean value) { return value; }',
        'Va.d': 'public static final boolean A = Boolean.getBoolean("cached");',
        'Qa.b': 'public static final boolean z = Boolean.getBoolean("cached");',
    }
    for name, methods in stubs.items():
        scope, short = name.rsplit('.', 1)
        f = work / (name.replace('.', '/') + '.java')
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(f'package {scope}; public class {short} {{ static {{ '
                     f'System.setProperty("loaded.{name}", "1"); }} {methods} }}')
    (work / 'Test.java').write_text('''
package com.sevtinge.hyperceiler.libhook.rules.camera;
class Test {
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        ClassLoader loader = Test.class.getClassLoader();
        var a = LabOptionsTarget.resolve(670006204, loader);
        var b = LabOptionsTarget.resolve(660005705, loader);
        check(a.property.getDeclaringClass().getName().equals("Vr.g"));
        check(b.property.getDeclaringClass().getName().equals("ur.g"));
        check(a.buildTabs.getName().equals("As") && b.buildTabs.getName().equals("yq"));
        check(a.labFlag.getName().equals("A") && b.labFlag.getName().equals("z"));
        check(LabOptionsTarget.resolve(670006205, loader) == null);
        check(LabOptionsTarget.resolve(-1, loader) == null);
        check(LabOptionsTarget.resolve(670006204, new ClassLoader(null){}) == null);
        check(System.getProperties().stringPropertyNames().stream().noneMatch(v -> v.startsWith("loaded.")));
        check(!a.labFlag.getBoolean(null) && "1".equals(System.getProperty("loaded.Va.d")));
        check(System.getProperty("loaded.Qa.b") == null);
    }
}
''')
    subprocess.run(['javac', '--release', '17', '-d', tmp, str(target),
                    *map(str, work.rglob('*.java'))], check=True)
    subprocess.run(['java', '-cp', tmp, pkg + '.Test'], check=True)
    print('PASS both lab tables, no eager initialization, missing class and unknown versions')
