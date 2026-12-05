#!/usr/bin/env python3
"""Validate widget move discovery without symbol or section evidence."""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--image',type=Path)
parser.add_argument('--image-3308',type=Path)
args=parser.parse_args()
with tempfile.TemporaryDirectory(prefix='hc-widget-move-features-') as tmp:
    d=Path(tmp)
    h=''
    for version,suffix in [('7751',''),('3308','_3308')]:
        f=json.loads((HERE/f'widget-move-{version}.json').read_text())
        h+=f'static Functions widget_move_fixture{suffix}(){{return {{\n'
        for row in f['functions']:
            h+='{'+str(row['va'])+',{'+','.join(map(str,row['words']))+'}},\n'
        h+='};}\n'
        h+=f'static const std::map<std::string,uint32_t> widget_move_roots{suffix}={{\n'
        for k,v in f['roots'].items():
            h+='{'+json.dumps(k)+','+str(v)+'},\n'
        h+='};\n'
    (d/'widget_move_fixture.h').write_text(h)
    subprocess.run(['c++','-std=c++20','-O2','-Wall','-Wextra','-Werror',
                    '-I'+str(ROOT/'app/src/main/cpp'),'-I'+str(d),str(HERE/'widget_move_test.cpp'),'-o',str(d/'test')],check=True)
    cmd=[str(d/'test')]
    if args.image:
        subprocess.run(cmd+[str(args.image)],check=True)
    if args.image_3308 or not args.image:
        subprocess.run(cmd+([str(args.image_3308),'3308'] if args.image_3308 else []),check=True)
source=(ROOT/'app/src/main/cpp/targets/home/home_layout_hooks.cpp').read_text()
a=source.index('bool sync_widget_move(bool enabled)');b=source.index('bool bind_dock_title_model()',a);body=source[a:b]
assert 'ensure_runtime_features()' in body
assert 'HomeLayoutEngineFindSymbol' not in body and 'dartscan::' not in body
assert 'g_runtime_features.widget_move' in body
header=(ROOT/'app/src/main/cpp/targets/home/home_widget_move.h').read_text()
assert 'imm9(code[c+1])!=closure' in header and 'imm9(code[p])!=grid' in header
assert 'code[c+1] != 0xf85e83a2U' not in header and 'code[p] != 0xf85f03a0U' not in header
print('Production widget move integration PASS: executable-only roots, actual context/grid frame producers and unchanged source-word publication')
