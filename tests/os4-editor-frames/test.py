# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production selector on shuffled and incompatible stub classes using JDK 17."""
import subprocess
from pathlib import Path
import tempfile

root = Path(__file__).resolve().parents[2]
package = 'com.sevtinge.hyperceiler.libhook.rules.mediaeditor'
src = root / 'library/libhook/src/main/java' / package.replace('.', '/') / 'PhotoFrameTargets.java'
owner = '''package pt;
public class a {
    static { if (System.nanoTime()!=0) throw new AssertionError("eager init"); }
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
'''
check = '''package %s;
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
}''' % package

for stub in (owner, owner.replace('static boolean e', 'boolean e'),
             owner.replace('i(){return true;}', 'k(){return true;}'),
             owner.replace('j(qc.b', 'j(Object'),
             owner.replace('boolean b(){return true;', 'int b(){return 0;')):
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        (folder/'Test.java').write_text(check)
        (folder/'a.java').write_text(stub)
        (folder/'b.java').write_text('package qc; public class b {}')
        subprocess.run(['javac', '--release', '17', '-d', tmp, str(src),
                        *map(str, folder.glob('*.java'))], check=True)
        subprocess.run(['java', '-cp', tmp, package + '.Test', str(stub == owner)], check=True)
print('PASS frame roles, independent classic condition, type guards and deferred initialization')

with tempfile.TemporaryDirectory() as tmp:
    test = Path(__file__).with_name('AiDeviceSupportTest.java')
    subprocess.run(['javac', '--release', '17', '-d', tmp, str(src.with_name('AiDeviceSupport.java')),
                    str(test)], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, package + '.AiDeviceSupportTest'], check=True)
