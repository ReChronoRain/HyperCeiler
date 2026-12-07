from pathlib import Path
import json,os,shlex,subprocess,tempfile
here=Path(__file__).resolve().parent
root=here.parents[1]
data=json.loads((here/'3308.json').read_text())
with tempfile.TemporaryDirectory(prefix='hc-dock-edit-') as directory:
    out=Path(directory);h='#include <vector>\n#include <cstdint>\n'
    for name,item in data.items():
        h+=f'uint32_t {name}_va={item["va"]};\n'
        h+=f'std::vector<uint32_t> {name}={{'+','.join(map(str,item['words']))+'};\n'
    (out/'fixture.h').write_text(h)
    exe=out/'test.exe'
    subprocess.run([*shlex.split(os.environ.get('CXX','c++')),'-std=c++20','-O2','-UNDEBUG','-Wall','-Wextra','-Werror',
        '-I'+str(root/'app/src/main/cpp'),'-I'+str(out),str(here/'runtime_test.cpp'),'-o',str(exe)],check=True)
    subprocess.run([str(exe)],check=True)
