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
