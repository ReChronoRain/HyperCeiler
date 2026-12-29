/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_feature_code.h"
#include "home_hotseat_capacity.h"
#include <array>
#include <optional>
#include <set>
namespace home_layout::features {
struct CapacityFeature {
    struct Site { uint32_t owner=0; CapacityResolved word{}; };
    std::array<Site,kCapacitySiteCount> sites{};
};
// AnimatedVectorDrawable.setCurrentPlayTime has the same four-word compare
// as the drag handler on 8.01.03.343. On every build, even when just one
// comparison remains, prove the count's source and use, then link the fixed
// seat getter back to the same phone mode as all other sites.
inline bool capacity_drag_source(const Code& code,const CapacityFeature::Site& site,
    uint32_t fixed_count,uint32_t max_count) {
    using namespace home_dynamic;
    Body b,limit,fixed;
    if(!code.body(site.owner,b)||!frame_size(b)||site.word.offset%4||fixed_count==max_count
        ||!code.body(max_count,limit)||limit.size()!=12||!code.prefix(fixed_count,33,fixed))return false;
    const size_t compare=site.word.offset/4;
    if(compare<14||compare+5!=b.size())return false;
    const size_t call=compare-8;
    uint32_t getter=0;
    // The list's virtual count is saved, then unboxed from the same stack
    // slot into X2. The result is returned immediately after the comparison.
    if(!movz(b[call-6],17)||(b[call-5]&0xffe0001fu)!=0xf2a00011u
        ||b[call-4]!=0x8b11001eu||b[call-3]!=0xf87e7abeu||b[call-2]!=0xd63f03c0u
        ||!stx(b[call-1],29,0)||!frame_slot(b,imm9(b[call-1]))
        ||!target(b[call],site.owner+uint32_t(call*4),getter)||getter!=fixed_count
        ||!ldx(b[call+1],29,1)||imm9(b[call+1])!=imm9(b[call-1])
        ||b[call+2]!=0x93417c22u||b[call+3]!=0x36000041u||b[call+4]!=0xf8407022u
        ||b[compare+1]!=0xaa0103e0u||b[compare+2]!=0xaa1d03efu
        ||b[compare+3]!=0xa8c179fdu||b[compare+4]!=0xd65f03c0u)return false;
    // The device-type branch selects the phone arm. Its call displacement
    // differs from max_count, but the destination and whole return must agree.
    uint32_t mode=0,phone_mode=0;
    constexpr uint32_t phone[]={0xf27c001fu,0x9a9f07e1u,0xd1000421u,0x927ff821u,
        0x91002821u,0x93417c20u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u};
    return limit[0]==0xa9bf79fdu&&limit[1]==0xaa0f03fdu
        &&fixed[0]==limit[0]&&fixed[1]==limit[1]&&fixed[11]==0x6b10001fu
        &&fixed[12]==0x54000161u&&target(limit[2],max_count+8,mode)
        &&target(fixed[23],fixed_count+23*4,phone_mode)&&mode==phone_mode
        &&std::equal(std::begin(phone),std::end(phone),limit.begin()+3)
        &&std::equal(std::begin(phone),std::end(phone),fixed.begin()+24);
}
// Join the live-count spacing division, list-load truncation, database reset
// and drag capacity decisions through their shared max-count producer. Names,
// symbol indexes, saved VAs and remembered field offsets are not identities.
inline std::optional<CapacityFeature> capacity_feature(const Code& code) {
    using namespace home_dynamic;
    struct Candidate {CapacityFeature::Site site;uint32_t root=0;};
    std::array<std::vector<Candidate>,kCapacitySiteCount> found;
    for(const auto& f:code.functions()) {
        const auto& b=f.words;if(!frame_size(b))continue;
        for(unsigned kind=0;kind<kCapacitySiteCount;++kind) {
            std::set<uint32_t> roots;
            if(kind==0) {
                if(!capacity_position_shape(b))continue;
                for(size_t i=0;i<b.size();++i) {uint32_t to=0;if(target(b[i],f.va+uint32_t(i*4),to))roots.insert(to);}
            } else {
                const auto& guard=kCapacitySites[kind].guard;
                for(size_t i=1;i+4<=b.size();++i) {
                    bool same=true;for(unsigned j=0;j<4;++j)
                        same&=(b[i+j]&operand_mask(guard[j]))==(guard[j]&operand_mask(guard[j]));
                    if(!same)continue;
                    const size_t reach=kind==5?12:kind==3?7:4;
                    for(size_t j=i>reach?i-reach:0;j<i;++j) {
                        uint32_t to=0;if(target(b[j],f.va+uint32_t(j*4),to))roots.insert(to);
                    }
                }
            }
            for(auto root:roots) {
                CapacityResolved word;
                if(capacity_site(b,f.va,kind,root,root,word))found[kind].push_back({{f.va,word},root});
            }
        }
    }
    std::optional<CapacityFeature> result;
    for(const auto& first:found[0]) {
        CapacityFeature candidate;candidate.sites[0]=first.site;bool complete=true;
        for(unsigned kind=1;kind<kCapacitySiteCount;++kind) {
            unsigned hits=0;
            for(const auto& part:found[kind])if((kind==3||part.root==first.root)
                && (kind==2 || part.site.owner!=first.site.owner)) {
                if(kind==3&&!capacity_drag_source(code,part.site,part.root,first.root))continue;
                candidate.sites[kind]=part.site;++hits;
            }
            if(hits!=1){complete=false;break;}
        }
        if(!complete||candidate.sites[1].owner!=candidate.sites[2].owner)continue;
        std::set<uint32_t> sites;
        std::set<uint32_t> owners;
        for(const auto& part:candidate.sites){sites.insert(part.owner+part.word.offset);owners.insert(part.owner);}
        if(sites.size()!=kCapacitySiteCount||owners.size()!=kCapacitySiteCount-1)continue;
        if(result)return {};result=candidate;
    }
    return result;
}
}
