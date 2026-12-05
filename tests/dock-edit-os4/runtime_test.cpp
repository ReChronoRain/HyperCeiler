#include "targets/home/home_dock_edit.h"
#include "fixture.h"
#include <cassert>
#include <iostream>
int main(){
    home_layout::DockEditFields fields;
    auto resolve=[&]{return home_layout::dock_edit_fields(getter,getter_va,rx,rx_va,update,fields);};
    assert(resolve());assert(fields.controller>0&&fields.value>0);
    auto original=getter;const int before=fields.controller;
    getter[2]+=4u<<12;assert(resolve()&&fields.controller==before+4);getter=original;
    getter_va+=0x10000;rx_va+=0x10000;assert(resolve());
    for(size_t i=0;i<9;++i){auto saved=getter[i];getter[i]=0xd503201f;assert(!resolve());getter[i]=saved;}
    for(size_t i=0;i<4;++i){auto saved=update[i];update[i]=0xd503201f;assert(!resolve());update[i]=saved;}
    auto saved=rx_va;rx_va+=4;assert(!resolve());rx_va=saved;
    // Preserve the legacy consumer ABI alongside the direct-rooting entry.
    auto modern=update;update[2]=0xd10061ef;update[3]=0xaa0103e0;update[4]=0xf81f83a1;
    assert(resolve());update=modern;
    auto rxOriginal=rx;rx.insert(rx.end(),rxOriginal.begin(),rxOriginal.end());assert(!resolve());
    std::cout<<"DOCK_EDIT_RUNTIME PASS: current/legacy entry, relocated getter/callee and field, corrupt roots, ambiguous Rx values\n";
}
