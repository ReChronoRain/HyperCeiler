# SPDX-License-Identifier: AGPL-3.0-or-later
"""用生产查询代码和内存数据库回归标题搜索、标点及中文输入。"""
from pathlib import Path
import re
import sqlite3
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2] / 'app/src/main/java/com/sevtinge/hyperceiler'
helper = (root / 'search/SearchHelper.java').read_text('utf8')
dao = (root / 'search/data/ModDao.java').read_text('utf8')
page = (root / 'home/HomePageFragment.java').read_text('utf8')
method = helper[helper.index('    static String prefixQuery('):helper.index('    public static void clearIndex()')]
title_sql = re.search(r'@Query\("(SELECT \* FROM mods WHERE instr[^"]+)"\)', dao)[1]
fts_sql = ''.join(re.findall(r'"([^"]+)"', dao[dao.index('@Query("SELECT mods.*'):dao.index('List<ModEntity> search(')]))
db = sqlite3.connect(':memory:')
db.execute('CREATE TABLE mods(id INTEGER PRIMARY KEY, title TEXT, groupName TEXT, item_order INTEGER)')
db.execute('CREATE VIRTUAL TABLE mods_fts USING fts4(title)')
titles = ['电池', '电池容量', '电池百分比%', 'USB 模式', 'USB audio', 'Wi-Fi', 'A_B', 'A"B', 'AB', 'ORANGE']
for i, t in enumerate(titles, 1):
    db.execute("INSERT INTO mods VALUES(?,?,'组',?)", (i,t,i))
    db.execute('INSERT INTO mods_fts(rowid,title) VALUES(?,?)', (i,t))
cases = {'电池':[1,2,3], '电池%':[], '电池_':[], '%':[3], '_':[7], '"':[8], '(' :[], ')':[],
         '*':[], 'A"B':[8], 'A_B':[7], 'U':[4,5], 'usb':[4,5], 'USB aud':[5],
         'OR':[10], 'A OR':[], 'wi-fi':[6], 'NEAR':[], ':':[], 'A*':[]}
with tempfile.TemporaryDirectory() as d:
    src = Path(d)/'Check.java'
    src.write_text('class Check {\n'+method+'''
    public static void main(String[] args) {
        for (String s:args) {
            String prefix = prefixQuery(s);
            System.out.println(prefix == null ? "L" : "F" + prefix);
        }
    }
}''', encoding='utf8')
    subprocess.run(['javac','--release','17','-encoding','UTF-8',str(src)], check=True)
    output = subprocess.check_output(['java','-cp',d,'Check',*cases], encoding='utf8').splitlines()
assert len(output) == len(cases)
for (q, expected), value in zip(cases.items(), output):
    sql, arg = (title_sql,q) if value == 'L' else (fts_sql,value[1:])
    assert [r[0] for r in db.execute(sql, {'query':arg})] == expected, q
assert 'if (trimmed.isEmpty()) return List.of();' in helper
assert page.count('mSearchGeneration++') >= 2 and '++mSearchGeneration' in page
assert page.count('generation != mSearchGeneration') >= 2 and 'sendMessageDelayed(request' in page
assert 'mSearchAdapter.refresh(null, "", false);' in page
print('搜索回归通过，核对', len(cases), '组查询和清空、退出、重建时的过期结果保护。')
