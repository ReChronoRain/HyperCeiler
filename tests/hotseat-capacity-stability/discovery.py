from pathlib import Path
import json,os,subprocess,tempfile
root=Path(__file__).resolve().parents[2]
fixture=json.loads(Path(__file__).with_name('3308.json').read_text())
data='Functions functions={'+','.join('{'+str(f['va'])+',{'+','.join(map(str,f['words']))+'}}' for f in fixture['functions'])+'};'
source=r'''
#include "targets/home/home_hotseat_capacity_feature.h"
#include "tests/runtime-feature-addressing/fixture_image.h"
#include <iostream>
''' + data + r'''
auto resolve(const Functions& f){auto bytes=image(f);auto code=Code::parse(bytes);assert(code);return capacity_feature(*code);}
int main(){
 auto plan=resolve(functions);assert(plan);
 // Symbols/sections are absent from the fixture. Follow the scalar position
 // body rather than the same-named dynamic-invocation wrapper.
 assert(plan->sites[0].word.offset&&plan->sites[1].owner==plan->sites[2].owner);
 auto moved=functions;for(auto& f:moved)f.va+=0x80000;
 auto rebased=resolve(moved);assert(rebased);
 for(unsigned i=0;i<kCapacitySiteCount;++i){
  assert(rebased->sites[i].owner==plan->sites[i].owner+0x80000);
  assert(rebased->sites[i].word.offset==plan->sites[i].word.offset);
  auto broken=functions;
  for(auto& f:broken)if(f.va==plan->sites[i].owner)f.words[plan->sites[i].word.offset/4]=0xd503201f;
  assert(!resolve(broken)); // Never publish only the insertion or spacing half.
 }
 auto missing=functions;missing.erase(missing.begin());assert(!resolve(missing));
 auto duplicate=functions;
 for(const auto& f:functions)if(f.va==plan->sites[6].owner){
  auto copy=f;copy.va+=0x1000000;
  for(size_t i=0;i<copy.words.size();++i){uint32_t to=0;
   if(home_dynamic::target(f.words[i],f.va+uint32_t(i*4),to))
    copy.words[i]=0x94000000u|(uint32_t((int64_t(to)-copy.va-int64_t(i*4))/4)&0x3ffffffu);
  }
  duplicate.push_back(copy);break;
 }
 assert(!resolve(duplicate));
 std::cout<<"capacity executable bank PASS: all eight consumers, sectionless image, relocation, missing/foreign/ambiguous refusal\n";
}
'''
with tempfile.TemporaryDirectory(prefix='hc-capacity-feature-')as temp:
 p=Path(temp);src=p/'test.cpp';exe=p/'test.exe';src.write_text(source)
 subprocess.run([os.environ.get('CXX','c++'),'-std=c++20','-O2','-UNDEBUG','-I'+str(root/'app/src/main/cpp'),'-I'+str(root),str(src),'-o',str(exe)],check=True)
 subprocess.run([str(exe)],check=True)
