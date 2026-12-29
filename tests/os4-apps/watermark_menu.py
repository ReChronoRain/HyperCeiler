# SPDX-License-Identifier: AGPL-3.0-or-later
"""Verify production menu selection and hook scope with JDK 17+ and KOTLIN_HOME."""
import os
from pathlib import Path
import subprocess
import tempfile

RULE = (Path(__file__).resolve().parents[2] / 'library/libhook/src/main/java/com/sevtinge'
        / 'hyperceiler/libhook/rules/mediaeditor/UnlockDisney.kt')

HARNESS = r"""
import java.lang.reflect.Modifier

class Owner
class Foreign
class Signal(val declaredClass: Class<*>)
class Read(val field: Signal)
class Flag(val descriptor: String, val declaredClass: Class<*>, count: Int = 1) {
    val modifiers = Modifier.STATIC
    val paramCount = 0
    val returnType = Boolean::class.javaPrimitiveType
    val usingFields = List(count) { Read(Signal(Owner::class.java)) }
}
class Menu(val invokes: List<Flag>)
fun select(builder: Menu): Set<String> {
    val owner = Owner::class.java
    // SELECT
    return checks.map { it.descriptor }.toSet()
}
class Call { var result: Boolean? = null }
class Target {
    lateinit var entry: (Call) -> Unit
    lateinit var exit: (Call) -> Unit
    fun createHook(block: Target.() -> Unit) = block()
    fun before(cb: (Call) -> Unit) { entry=cb }
    fun after(cb: (Call) -> Unit) { exit=cb }
    fun sample() = Call().also(entry).result
}
fun attach(builder: Target, check: Target, isPrincess: Boolean) {
    // ATTACH
}
fun main() {
    val a = Flag("red", Owner::class.java)
    val b = Flag("blue", Owner::class.java)
    val c = Flag("green", Foreign::class.java)
    val unrelated = Flag("multi", Owner::class.java, 2)
    for (i in 0..63) {
        val items = listOf(a, b, c, unrelated, a).shuffled(kotlin.random.Random(i))
        check(select(Menu(items)) == setOf("red", "blue", "green"))
        check(select(Menu(items + Flag("extra", Foreign::class.java))).isEmpty())
        check(select(Menu(items.filter { it !== c })).isEmpty())
        check(select(Menu(listOf(a, b, Flag("third", Owner::class.java)))).isEmpty())
    }
    for (value in listOf(true, false)) {
        val menu = Target()
        val flag = Target()
        attach(menu, flag, value)
        check(flag.sample() == null)
        repeat(2) { menu.sample() }
        val other = java.util.concurrent.FutureTask<Boolean?> { flag.sample() }
        Thread(other).start()
        check(other.get() == null)
        repeat(2) { check(flag.sample() == value); menu.exit(Call()) }
        check(flag.sample() == null)
    }
    println("PASS menu selection, ambiguous/missing candidates, nesting, thread isolation and cleanup")
}
"""


def main():
    source = RULE.read_text('utf8')
    select = source[source.index('val checks ='):source.index('MethodDataList(listOf(builder)')]
    select = select.replace('return@optionalMemberList MethodDataList()', 'return emptySet()')
    attach = source[source.index('val depth ='):source.index('\n    }', source.index('val depth ='))]
    kotlin = Path(os.environ['KOTLIN_HOME'])
    with tempfile.TemporaryDirectory() as work:
        src = Path(work) / 'Check.kt'
        src.write_text(HARNESS.replace('// SELECT', select).replace('// ATTACH', attach), 'utf8')
        jar = Path(work) / 'test.jar'
        subprocess.run(['java', '-cp', kotlin / 'lib/kotlin-compiler.jar',
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-kotlin-home', kotlin,
                        '-d', jar, src], check=True)
        subprocess.run(['java', '-cp', os.pathsep.join([str(jar), str(kotlin / 'lib/kotlin-stdlib.jar')]),
                        'CheckKt'], check=True)


if __name__ == '__main__':
    main()
