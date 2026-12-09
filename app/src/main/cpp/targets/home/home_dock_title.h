/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_dynamic_layout.h"
#include <algorithm>
#include <array>
#include <span>
#include <optional>
namespace home_layout {
constexpr int32_t kDockTitleMagic=0x48434454; // HCDT; optional trailing extension
template<class Read> bool read_dock_title(Read read,bool& out,bool optional=true,bool* present=nullptr) {
    out=false;if(present)*present=false;int32_t magic=0,enabled=0;
    if(!read(magic))return optional;
    if(magic!=kDockTitleMagic||!read(enabled)||enabled<0||enabled>1)return false;
    out=enabled!=0;if(present)*present=true;return true;
}
// The two model implementations have different metadata offsets. Validate the
// actual getter called by this builder, including all five stock hotseat IDs.
inline bool dock_title_hotseat_getter(std::span<const uint32_t> b) {
    if(b.size()!=20||(b[0]&0xffe0001fu)!=0xd2800011u)return false;
    // Both hops read object fields, so their offsets belong to the installed
    // image. The compressed model reference uses an unscaled 32-bit load whose
    // privilege/RCpc bits are an encoding choice; keep the width, base and
    // destination roles and derive the offset instead of pinning either.
    if((b[1]&0xffc003ffu)!=0xb8400022u||b[2]!=0x8b1c8042u
        ||!home_dynamic::ldx(b[3],2,1)||!home_dynamic::field(home_dynamic::imm9(b[3])))return false;
    constexpr uint32_t tail[]={0xb101943f,0x540000e0,0xb101983f,0x540000a0,
        0xb1019c3f,0x54000060,0xb101a43f,0x54000061,0x910082c0,0x14000006,
        0xb101a83f,0x910082d0,0x9100c2d1,0x9a910202,0xaa0203e0,0xd65f03c0};
    return std::equal(std::begin(tail),std::end(tail),b.begin()+4);
}
struct DockTitleGate {size_t offset;uint32_t replacement;};
// A builder excludes one location per typed predicate. The installed launcher
// decides how many; only the per-bank replay budget is fixed.
constexpr size_t kMaxDockTitleGates=4;
struct DockTitlePlan {
    std::vector<DockTitleGate> gates;uint32_t hotseat_getter;
    std::vector<uint32_t> locations;
    size_t alpha_offset;std::array<int32_t,6> alpha_fields;
};
// Preserve explicit hide-title/null guards and the empty-widget return.
// Walk the whole exclusion chain: each gate is identified by its own polarity
// and branch target, never by a fixed position or a fixed number of locations.
inline std::optional<DockTitlePlan> resolve_dock_title(std::span<const uint32_t> b,
    uint32_t va,uint32_t dock_scope) {
    using namespace home_dynamic;
    if(b.size()<20||b[0]!=0xa9bf79fdu||b[1]!=0xaa0f03fdu)return {};
    std::optional<DockTitlePlan> result;
    auto bit_target=[&](size_t i){int32_t jump=int32_t(((b[i]>>5)&0x3fff)<<18)>>18;return int64_t(i)+jump;};
    for(size_t i=5;i+11<b.size();++i){uint32_t hotseat=0;
        if(!ldw(b[i-5],0,1)||!field(imm9(b[i-5]))||b[i-4]!=0x8b1c8021u
            ||!ux(b[i-3],27,16)||b[i-2]!=0x6b10003fu
            ||(b[i-1]&0xff00001fu)!=0x54000000u
            ||(b[i]&0xfff8001fu)!=0x36200001u||b[i+1]!=0xaa0003e1u
            ||!target(b[i+2],va+uint32_t((i+2)*4),hotseat))continue;
        std::vector<DockTitleGate> gates;std::vector<uint32_t> locations;
        size_t at=i+3;bool closed=false;
        while(at+4<b.size()&&gates.size()<kMaxDockTitleGates){
            const uint32_t gate=b[at];
            if((gate&0xfff8001fu)==0x36200000u){
                // True selects the empty widget; never take that arm.
                gates.push_back({at*4,0xd503201fu});
            }else if((gate&0xfff8001fu)==0x37200000u){
                // False selects the text widget; always take that arm.
                const int32_t jump=int32_t(((gate>>5)&0x3fff)<<18)>>18;
                gates.push_back({at*4,0x14000000u|(uint32_t(jump)&0x03ffffffu)});
                closed=true;++at;break;
            }else break;
            ++at;
            if(at<b.size()&&ldx(b[at],29,1)&&slot(imm9(b[at])))++at;
            uint32_t callee=0;
            if(at>=b.size()||!target(b[at],va+uint32_t(at*4),callee))break;
            locations.push_back(callee);++at;
        }
        if(!closed||gates.size()<2||locations.size()+1!=gates.size())continue;
        const size_t empty=at,text=at+4;
        if(text+3>=b.size())continue;
        if((b[empty]&0xffc003ffu)!=0xf9400360u // pool-root empty widget
            ||b[empty+1]!=0xaa1d03efu||b[empty+2]!=0xa8c179fdu||b[empty+3]!=0xd65f03c0u)continue;
        if(bit_target(i)!=int64_t(empty))continue;
        bool targets=true;unsigned scopes=0;
        for(size_t g=0;g<gates.size();++g)
            targets&=bit_target(gates[g].offset/4)==int64_t(g+1==gates.size()?text:empty);
        for(auto callee:locations)if(callee==dock_scope)++scopes;
        // The Dock exclusion is the semantic anchor of this feature. A caller
        // that already knows it requires exactly one match; zero derives it.
        if(!targets||(dock_scope&&scopes!=1))continue;
        if(result)return {};
        std::optional<size_t> alpha;
        // AllocateClosure -> frame local -> allocate builder -> mov -> reload
        // closure -> four-word builder/child initialization -> reload animation.
        for(size_t j=text;j+5<b.size();++j){uint32_t allocator=0;
            if(j<5||!stx(b[j],29,1)||!slot(imm9(b[j]))
                ||!mem(b[j+1],0xb8000000u,1,0)||!field(imm9(b[j+1]))
                ||!ldx(b[j+2],29,0)||!slot(imm9(b[j+2]))
                ||!mem(b[j+3],0xb8000000u,1,0)||!field(imm9(b[j+3]))
                ||!ldx(b[j+4],29,0)||!slot(imm9(b[j+4]))
                ||!mem(b[j+5],0xb8000000u,1,0)||!field(imm9(b[j+5]))
                ||b[j-2]!=0xaa0003e1u||!ldx(b[j-1],29,0)
                ||!target(b[j-3],va+uint32_t((j-3)*4),allocator)
                ||!stx(b[j-4],29,0)||imm9(b[j-4])!=imm9(b[j-1]))continue;
            if(alpha){return {};}alpha=j*4;
        }
        if(!alpha||i<8||!ldx(b[i-8],29,0)||!slot(imm9(b[i-8])))return {};
        const size_t a=*alpha/4;
        result=DockTitlePlan{std::move(gates),hotseat,std::move(locations),*alpha,
            {imm9(b[i-8]),imm9(b[a]),imm9(b[a+2]),imm9(b[a+1]),imm9(b[a+3]),imm9(b[a+5])}};
    }
    return result;
}
}
