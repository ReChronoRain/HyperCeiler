from pathlib import Path
import json,os,subprocess,tempfile
root=Path(__file__).resolve().parents[2]
data=json.loads(Path(__file__).with_name('3308.json').read_text())
fixture='Functions functions={'+','.join('{'+str(f['va'])+',{'+','.join(map(str,f['words']))+'}}' for f in data['functions'])+'};'
source=r'''
#include "targets/home/home_indicator_feature_resolver.h"
#include "tests/runtime-feature-addressing/fixture_image.h"
#include <iostream>
''' + fixture + r'''
auto resolve(const Functions& f){auto bytes=image(f);auto code=Code::parse(bytes);assert(code);return indicator_policy_feature(*code);}
int main(){
 auto plan=resolve(functions);assert(plan&&plan->result==plan->gate+32&&plan->builder_owns_visibility);
 auto moved=functions;for(auto& f:moved)f.va+=0x80000;
 auto relocated=resolve(moved);assert(relocated&&relocated->owner==plan->owner+0x80000);
 assert(relocated->gate==plan->gate&&relocated->result==plan->result);
 // Both visibility tests, the empty return and the dot builder retain their
 // original destinations. No replay enters the overwritten 16-byte bank.
 auto at=std::find_if(functions.begin(),functions.end(),[&](auto&f){return f.va==plan->owner;});assert(at!=functions.end());
 const auto r=plan->result/4,g=plan->gate/4;
 auto tb=[&](size_t i){return int64_t(i)+(int32_t(at->words[i]<<13)>>18);};
 assert(tb(r)==int64_t(r+7)&&tb(r+2)==int64_t(r+7)&&tb(g+3)==int64_t(r+7));
 assert(at->words[r+4]==0xaa1d03ef&&at->words[r+6]==0xd65f03c0);
 assert(plan->empty_pool==home_dynamic::uoff(at->words[r+3]));
 for(auto word:{g+3,g+5,g+7,r+2,r+3,r+7,r+11}){
  auto broken=functions;for(auto&f:broken)if(f.va==plan->owner)f.words[word]=0xd503201f;
  assert(!resolve(broken));
 }
 auto missing=functions;missing.erase(std::remove_if(missing.begin(),missing.end(),[&](auto&f){return f.va==plan->editing;}),missing.end());assert(!resolve(missing));
 auto duplicate=functions;auto copy=*at;copy.va+=0x100000;
 for(size_t i=0;i<copy.words.size();++i){uint32_t target=0;
  if(home_dynamic::target(at->words[i],at->va+uint32_t(i*4),target))copy.words[i]=0x94000000u|(uint32_t((int64_t(target)-copy.va-int64_t(i*4))/4)&0x3ffffffu);
 }
 duplicate.push_back(copy);assert(!resolve(duplicate));
 std::cout<<"indicator policy PASS: linked editing/capture graph, frame/register roles, empty/dot destinations, relocation and missing/ambiguous refusals\n";
}
'''
with tempfile.TemporaryDirectory(prefix='hc-indicator-policy-')as work:
 p=Path(work);src=p/'test.cpp';exe=p/'test.exe';src.write_text(source)
 subprocess.run([os.environ.get('CXX','c++'),'-std=c++20','-O2','-UNDEBUG','-I'+str(root/'app/src/main/cpp'),'-I'+str(root),str(src),'-o',str(exe)],check=True)
 subprocess.run([str(exe)],check=True)
