from pathlib import Path
import json, os, subprocess, tempfile
root=Path(__file__).resolve().parents[2]
source=(root/'app/src/main/cpp/targets/home/home_layout_hooks.cpp').read_text(encoding='utf8')
start=source.index('extern "C" void hc_folder_closed_size_body(')
end=source.index('\n}\n',start)+3
data=json.loads((Path(__file__).parent/'3308.json').read_text())
prefix='''
#include "targets/home/home_folder_closed_size.h"
#include "tests/runtime-feature-addressing/fixture_image.h"
#include <cmath>
#include <iostream>
struct Slot{};Slot g_slots[1];constexpr int kFolderClosedSizeSlot=0;
bool ready=true;namespace nhk {bool slot_ready(const Slot&){return ready;}}
home_layout::features::FolderClosedSize hc_folder_closed_shape;
uint64_t hc_small_folder_scale_bits=0,hc_big_folder_scale_bits=0,hc_medium_folder_scale_bits[2]{};
template<class T>void put(uintptr_t p,T v){std::memcpy((void*)p,&v,sizeof(v));}
template<class T>T get(uintptr_t p){T v;std::memcpy(&v,(void*)p,sizeof(v));return v;}
uint64_t bits(double d){uint64_t v;std::memcpy(&v,&d,8);return v;}
'''
fixture='Functions functions={' + ','.join('{'+str(f['va'])+',{'+','.join(map(str,f['words']))+'}}' for f in data['functions'])+'};\n'
main=r'''
int main(){
 auto raw=image(functions);auto code=Code::parse(raw);assert(code);
 auto shape=folder_closed_size(*code);assert(shape);hc_folder_closed_shape=*shape;
 // Rebase every function independently of the APK's original address.
 auto moved=functions;for(auto& f:moved)f.va+=0x40000;
 auto moved_raw=image(moved);auto moved_code=Code::parse(moved_raw);
 auto relocated=folder_closed_size(*moved_code);assert(relocated&&relocated->owner==shape->owner+0x40000);
 auto bad=functions;bad[0].words[shape->site/4+2]^=0x400;
 auto bad_raw=image(bad);assert(!folder_closed_size(*Code::parse(bad_raw)));
 alignas(16) unsigned char saved[704]{},frame[1024]{},object[256]{};
 auto bank=(uintptr_t)saved,fp=(uintptr_t)frame+512,meta=(uintptr_t)object+1;
 put(bank+8,meta);hc_small_folder_scale_bits=bits(1.4);hc_big_folder_scale_bits=bits(.7);
 hc_medium_folder_scale_bits[0]=bits(.8);hc_medium_folder_scale_bits[1]=bits(1.2);
 const int spans[][2]={{1,1},{2,2},{3,1},{1,3}};double factors[]={1.4,.7,.8,1.2};
 for(unsigned k=0;k<4;++k){
  put(meta+shape->width_span,int64_t(spans[k][0]));put(meta+shape->height_span,int64_t(spans[k][1]));
  put(fp+shape->width_frame,100.);put(bank+192,60.);
  hc_folder_closed_size_body(bank,fp);
  assert(std::abs(get<double>(fp+shape->width_frame)-100*factors[k])<1e-8);
  assert(std::abs(get<double>(bank+192)-60*factors[k])<1e-8);
 }
 ready=false;put(fp+shape->width_frame,100.);put(bank+192,60.);
 hc_folder_closed_size_body(bank,fp);assert(get<double>(fp+shape->width_frame)==100.&&get<double>(bank+192)==60.);
 ready=true;put(meta+shape->width_span,int64_t(-1));hc_folder_closed_size_body(bank,fp);
 assert(get<double>(fp+shape->width_frame)==100.&&get<double>(bank+192)==60.);
 std::cout<<"folder closed Size PASS: runtime provenance, relocation, rejection, independent scales and neutral/disabled paths\n";
}
'''
with tempfile.TemporaryDirectory(prefix='hc-folder-closed-') as temp:
 out=Path(temp);cpp=out/'test.cpp';exe=out/'test.exe'
 cpp.write_text(prefix+source[start:end]+fixture+main,encoding='utf8')
 subprocess.run([os.environ.get('CXX','c++'),'-std=c++20','-UNDEBUG','-I'+str(root/'app/src/main/cpp'),'-I'+str(root),str(cpp),'-o',str(exe)],check=True)
 subprocess.run([str(exe)],check=True)
