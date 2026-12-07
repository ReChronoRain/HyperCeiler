from pathlib import Path
import json,os,shlex,subprocess,tempfile
here=Path(__file__).resolve().parent
root=here.parents[1]
data=json.loads((here/'motion-3308.json').read_text())
with tempfile.TemporaryDirectory(prefix='hc-dock-callback-') as directory:
    out=Path(directory);header='#include <vector>\n#include <cstdint>\n'
    for name,value in data.items():
        header+=f'const uintptr_t {name}_va={value["va"]};\n'
        header+=f'const std::vector<uint32_t> {name}_words={{'+','.join(map(str,value['words']))+'};\n'
    (out/'motion_fixture.h').write_text(header)
    binary=out/'test.exe'
    subprocess.run([*shlex.split(os.environ.get('CXX','c++')),'-std=c++20','-O2','-UNDEBUG','-Wall','-Wextra','-Werror',
        '-I'+str(root/'app/src/main/cpp'),'-I'+str(out),str(here/'DockMotionCallbackTest.cpp'),'-o',str(binary)],check=True)
    subprocess.run([str(binary)],check=True)
