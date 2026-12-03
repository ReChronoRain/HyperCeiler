#!/usr/bin/env python3
import argparse
import os
from pathlib import Path
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True

TESTS_ROOT = Path(__file__).resolve().parents[1]
if str(TESTS_ROOT) not in sys.path:
    sys.path.insert(0, str(TESTS_ROOT))

import hyperceiler_test_paths as test_paths


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument('--java', default='java')
    p.add_argument('--kotlin-home', type=Path, default=test_paths.KOTLIN_HOME)
    a = p.parse_args()
    test = Path(__file__).resolve().parent
    root = test.parents[1]
    production = (
        root
        / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/statusbar/clock/support/ClockIslandAvoidancePolicy.kt'
    )
    with tempfile.TemporaryDirectory(prefix='hc-clock-island-') as output:
        jar = Path(output) / 'test.jar'
        subprocess.run(
            [
                a.java,
                '-cp',
                str(a.kotlin_home / 'lib/kotlin-compiler.jar'),
                'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                '-kotlin-home',
                str(a.kotlin_home),
                '-Werror',
                '-jvm-target',
                '17',
                '-d',
                str(jar),
                str(production),
                str(test / 'ClockIslandAvoidanceTest.kt'),
            ],
            check=True,
        )
        subprocess.run(
            [
                a.java,
                '-cp',
                os.pathsep.join([str(jar), str(a.kotlin_home / 'lib/kotlin-stdlib.jar')]),
                'com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support.ClockIslandAvoidanceTestKt',
            ],
            check=True,
        )


if __name__ == '__main__':
    main()
