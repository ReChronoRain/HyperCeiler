"""Create a conservative inventory. A source reference alone does not establish a working hook."""
from collections import defaultdict, Counter
from pathlib import Path
import csv, json, re, sys
from xml.etree import ElementTree as E
source = Path(__file__).resolve().parents[2]
out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
core = source / 'library/core/src/main'
lib = source / 'library/libhook/src/main'
def read(p):
    return p.read_text(encoding='utf-8-sig')
def write(name, rows):
    with (out/name).open('w',encoding='utf-8-sig',newline='') as f:
        csv.writer(f).writerows(rows)
def clean(s):
    return re.sub(r'("(?:\\.|[^"\\])*")|/\*.*?\*/|//[^\n]*',lambda m:m[1] or ' ',s,flags=re.S)

# Device observations are external input. Do not carry the previous run's results to a new ROM.
evidence = json.loads(read(Path(sys.argv[3]))) if len(sys.argv) == 4 else {}
observed = evidence.get("keys", {})
init = evidence.get("init", {})
versions = {}
for l in read(Path(sys.argv[2])).splitlines():
    k,v = l.split(maxsplit=1)
    versions[k] = v.removeprefix('versionName=')
scopes = [s.strip() for s in read(lib/'resources/META-INF/xposed/scope.list').splitlines() if s.strip()]
modules = defaultdict(list)
for f in sorted((lib/'java').rglob('*')):
    if f.suffix not in ('.java','.kt') or 'app' not in f.parts:continue
    for block in re.findall(r'@HookBase\s*\(([^)]*)\)',clean(read(f))):
        target = re.search(r'targetPackage\s*=\s*"([^"]+)"',block)
        if not target:continue
        gates = re.findall(r'((?:max|min)(?:Sdk|OSVersion)|deviceType)\s*=\s*([\w.]+)',block)
        modules[target[1]].append(f.stem+' '+','.join(k+'='+v for k,v in gates))
rows=[['上游作用域','实机版本或系统版本','能否查到','源码中直接声明的模块及限制（未解析间接声明）','本轮检测到初始化的规则（非功能验收）']]
for pkg in scopes:
    version=versions.get(pkg,'')
    rows.append([pkg,version if version!='absent' else '', '查到' if version and version!='absent' else '未查到',
                 ' | '.join(modules[pkg if pkg!='system' else 'android'] or modules[pkg]), ", ".join(sorted(set(init.get(pkg, []))))])
write('scopes.csv',rows)
strings={}
for locale in ('values','values-zh-rCN'):
    for f in sorted((core/'res'/locale).glob('*.xml')):
        for item in E.parse(f).getroot().findall('string'):
            strings[item.get('name')]=''.join(item.itertext()).strip()
def title(value):
    return strings.get(value.removeprefix('@string/'),value)
gates = read(core/'java/com/sevtinge/hyperceiler/hooker/home/HomeOS4AdaptationGate.java')
allowed={}
for xml,key in [('home_title_new','TITLE'),('home_recent','RECENT'),('home_other_new','OTHER'),('home_gesture','GESTURE')]:
    section=gates.split('ADAPTED_'+key+'_KEYS = Set.of(',1)[1].split(');',1)[0]
    allowed[xml]=set(re.findall('"([^"]+)"',section))
allowed['home_drawer']={'prefs_key_home_drawer_hide_search'}
refs=defaultdict(set)
for tree in (lib/'java',source/'app/src/main/cpp'):
    for p in tree.rglob('*'):
        if p.suffix not in ('.kt','.java','.cpp','.h','.hpp'):continue
        for token in set(re.findall('"([a-zA-Z_][a-zA-Z_0-9]+)"',clean(read(p)))):
            refs[token.removeprefix('prefs_key_')].add(p.name)
prefix='{http://schemas.android.com/apk/res/android}'
app='{http://schemas.android.com/apk/res-auto}'
data=defaultdict(list)
for xml in sorted((core/'res/xml').glob('*.xml')):
    root=E.parse(xml).getroot()
    for e in root.iter():
        tag=e.tag.split('.')[-1]
        key=e.get(prefix+'key') or e.get(app+'key')
        if not key or tag.endswith(('Category','Screen')):continue
        status='待实测'
        if xml.stem in allowed and key not in allowed[xml.stem]:status='OS4 桌面设置页受限'
        if versions.get(root.get(app+'quick_restart')) == 'absent':status='本机缺目标应用'
        if xml.stem=='weather' and evidence.get('weather_mismatch'):status='本机天气原生版本未匹配'
        if xml.stem=='various_mipad':status='平板专属页'
        name=key.removeprefix('prefs_key_')
        if name in observed and status=='待实测':
            status=observed[name]
        if (e.get(prefix+'fragment') or e.get(app+'inflatedXml')) and status=='待实测':status='页面入口'
        data[key].append((title(e.get(prefix+'title') or e.get(app+'title','')),xml.name,tag,
              e.get(prefix+'dependency',''),root.get(app+'quick_restart',''),status))
rows=[['设置键','标题','页面 XML','控件','依赖项','页面声明的重启目标','Hook 层直接引用文件（不含拼接和常量间接引用）','本次证据']]
for key,values in sorted(data.items()):
    parts=[' | '.join(sorted(set(filter(None,v)))) for v in zip(*values)]
    rows.append([key,*parts[:-1],', '.join(sorted(refs[key.removeprefix('prefs_key_')])),parts[-1]])
write('settings.csv',rows)
unknown=set(observed)-{k.removeprefix("prefs_key_") for k in data}
if unknown:
    raise ValueError("Evidence for missing keys: " + str(sorted(unknown)))
stats=dict(observation=evidence.get("device"),scope_count=len(scopes), present=sum(versions.get(p,'absent')!='absent' for p in scopes),
           missing=[p for p in scopes if versions.get(p,'absent')=='absent'],unique_xml_keys=len(data),
           by_evidence=Counter(row[-1] for row in rows[1:]))
(out/'coverage.json').write_text(json.dumps(stats,ensure_ascii=False,indent=2),encoding='utf8')
print(stats)
