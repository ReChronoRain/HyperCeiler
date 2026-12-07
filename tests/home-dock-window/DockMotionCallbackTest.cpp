#include "targets/home/dock_native_resolver.h"
#include "motion_fixture.h"
#include <cassert>
#include <iostream>
using namespace dock_motion;
int main(){
    auto callbacks=scale_callbacks({{callback_va,callback_words}});
    assert(callbacks.size()==1&&callbacks[0].commit&&callbacks[0].alpha_receiver>=0);
    Match use{setter_use_va,setter_use_words};
    auto boxed=box_before_call(use,setter_use_words.size()-1);assert(boxed);
    assert(boxed->receiver_offset==callbacks[0].alpha_receiver);
    auto relocated=scale_callbacks({{callback_va+0x100000,callback_words}});
    assert(relocated.size()==1&&relocated[0].commit==callbacks[0].commit+0x100000);
    auto bad=callback_words;
    for(size_t i=0;i+1<bad.size();++i)if(is_ldur_d(bad[i])&&rd(bad[i])==1){
        auto corrupt=bad;corrupt[i]=0xd503201f;
        assert(scale_callbacks({{callback_va,corrupt}}).empty());
    }
    // The original two-notifier callback remains accepted.
    std::vector<uint32_t> legacy;unsigned calls=0;
    for(auto w:callback_words){legacy.push_back(w);if(is_bl(w)&&++calls==2)break;}
    legacy.insert(legacy.end(),{0xaa1603e0,0xaa1d03ef,0xa8c179fd,0xd65f03c0});
    auto old=scale_callbacks({{callback_va,legacy}});assert(old.size()==1&&!old[0].commit);
    std::cout<<"Dock callback tests passed: extended/legacy callbacks, relocation, actual receiver and corrupted projection\n";
}
