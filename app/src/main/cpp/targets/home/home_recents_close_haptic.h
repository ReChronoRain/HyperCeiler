/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_recent_dismiss.h"
#include <algorithm>
namespace home_layout::features::close_haptic {
using namespace home_dynamic;
struct Plan {uint32_t commit=0,stock=0,after_stock=0;};
// Current ARM64 Dart register/local-CFG contracts. No symbol/RVA/pool field is
// used for lookup. The whole guarded manual vertical-drag owner links its
// accepted branch to the status tracker and its optional original haptic.
namespace shapes {
inline constexpr uint32_t vertical[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10121efu,0xf81f83a1u,0xf81f03a2u,0xd2800041u,0x9427853eu,0xf85f83a1u,
    0xf81e83a0u,0xb800f001u,0xf9403f40u,0xf94e8000u,0xf9402370u,0x6b10001fu,0x54000061u,0xf97bf362u,
    0x942781aau,0x91402b70u,0xf941de10u,0xf90001f0u,0xf9402b64u,0x97e2f00fu,0xaa0003e3u,0xf85f83a0u,
    0x9100c2c2u,0xf81e03a3u,0xb807f002u,0xb840b001u,0x8b1c8021u,0x6b16003fu,0x54002de0u,0xb840b024u,
    0x8b1c8084u,0xb8443081u,0x8b1c8021u,0x97f5f7e9u,0x9140db70u,0xf9470210u,0x6b10001fu,0x540000a1u,
    0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0xf9403f40u,0xf953b400u,0x6b16001fu,0x540000a1u,
    0xf97bf770u,0xf90001f0u,0xf9402b64u,0x97e2eff1u,0xb84e7001u,0x8b1c8021u,0x37200341u,0xf85f83a2u,
    0xb8433040u,0x8b1c8000u,0xf9402370u,0x6b10001fu,0x54002a40u,0xb841b001u,0x8b1c8021u,0xf85ff020u,
    0xd34c7c00u,0xd13ff81eu,0xf87e7abeu,0xd63f03c0u,0xaa0003e1u,0xf85f83a0u,0xb8427002u,0x8b1c8042u,
    0xf9402370u,0x6b10005fu,0x540028e0u,0xfc407020u,0xfc407041u,0x1e611802u,0x4ea21c43u,0x14000010u,
    0xf85f83a0u,0x91413771u,0xfd444620u,0xb84a7001u,0x8b1c8021u,0xfc40f021u,0xb841f001u,0x8b1c8021u,
    0xf9402370u,0x6b10003fu,0x54002740u,0xfc407022u,0x1e602843u,0x1e631820u,0x4ea01c03u,0xf85f03a1u,
    0x6e221c42u,0xfc1c83a3u,0xb840b022u,0x8b1c8042u,0xb8407041u,0x8b1c8021u,0xfc40f024u,0xfc1d03a4u,
    0xb842b001u,0x8b1c8021u,0xf9402370u,0x6b10003fu,0x54002560u,0xb8427002u,0x8b1c8042u,0xf9402370u,
    0x6b10005fu,0x54002520u,0xfc407020u,0xfc407041u,0x4e61f405u,0x1e6140a6u,0xfc1d83a6u,0x1e632040u,
    0x5400142bu,0x1e642040u,0x540013abu,0xaa0003e1u,0x4ea31c60u,0x4ea41c81u,0x940001f2u,0x37200060u,
    0xf85f83a0u,0x14000009u,0xf85f83a0u,0x91402f71u,0xfd461e20u,0xb84a7001u,0x8b1c8021u,0xfc407021u,
    0x1e612000u,0x5400118bu,0x910082c1u,0xd2802762u,0xf9403b64u,0x941ddc48u,0xf85f83a1u,0xb8483020u,
    0x8b1c8000u,0x362002a0u,0xfc5c83a1u,0x6e201c00u,0x1e602020u,0x54000061u,0x6e211c21u,0x14000007u,
    0x1e612000u,0x5400006du,0x1e614020u,0x14000002u,0x4ea11c20u,0x4ea01c01u,0x91402f71u,0xfd43de20u,
    0x1e602020u,0x910082d0u,0x9100c2d1u,0x9a91c200u,0x36200040u,0x941f6bdau,0xf85f83a0u,0xfc5d83a1u,
    0xfc5d03a0u,0xb8433002u,0x8b1c8042u,0xf9402370u,0x6b10005fu,0x54001e00u,0xf81f03a2u,0x9143ab61u,
    0xf9426421u,0x97ffc50du,0xfc5d83a0u,0xa9460742u,0x91004042u,0xeb02003fu,0x54001d49u,0xf9003342u,
    0xd1003c42u,0xd29c2b81u,0xf2a00061u,0xf81ff041u,0xfc007040u,0xf90001e0u,0xf85f03a1u,0x91404764u,
    0xf9408c84u,0x97e2eacau,0xfc5d03a0u,0xa9460341u,0x91004021u,0xeb01001fu,0x54001c29u,0xf9003341u,
    0xd1003c21u,0xd29c2b80u,0xf2a00060u,0xf81ff020u,0xfc007020u,0x9143ab62u,0xf9426842u,0x9143ab63u,
    0xf9426c63u,0x941c68d8u,0xfc407000u,0xf85f03a1u,0x94000165u,0xf85f83a1u,0x94000121u,0xf85f83a0u,
    0xb840b001u,0x8b1c8021u,0x6b16003fu,0x54001a20u,0xb840b022u,0x8b1c8042u,0xb8443041u,0x8b1c8021u,
    0x9140db62u,0xf9470042u,0x97db0224u,0xf85f83a1u,0xb840b020u,0x8b1c8000u,0x6b16001fu,0x540018c0u,
    0xb840f002u,0x8b1c8042u,0x6b16005fu,0x54000100u,0xb840b003u,0x8b1c8063u,0xa90009e3u,0xaa0203e0u,
    0xf9412364u,0xf841f002u,0xd63f0040u,0x97e07a81u,0x9100c2c0u,0xf9403f41u,0xf91ec420u,0xf9403f40u,
    0xf953b400u,0x6b16001fu,0x540000a1u,0xf97bf770u,0xf90001f0u,0xf9402b64u,0x97e2ef26u,0xb84e7001u,
    0x8b1c8021u,0x37201061u,0xf85f83a0u,0xb840b001u,0x8b1c8021u,0x6b16003fu,0x54001500u,0xb8413020u,
    0x8b1c8000u,0x6b16001fu,0x540000e0u,0xb840b022u,0x8b1c8042u,0xa90001e2u,0xf9412364u,0xf841f002u,
    0xd63f0040u,0xf85e03a1u,0x910082c2u,0x97f13203u,0x14000070u,0xfc5d03a0u,0x14000004u,0x4ea41c80u,
    0x14000002u,0x4ea41c80u,0xb8433002u,0x8b1c8042u,0xf9402370u,0x6b10005fu,0x54001220u,0xf81f03a2u,
    0x9143ab61u,0xf9426421u,0x97ffc49cu,0xf90001e0u,0xf85f03a1u,0xf94c7b62u,0x91404764u,0xf9408c84u,
    0x97e2ea63u,0xfc5d03a0u,0xa9460341u,0x91004021u,0xeb01001fu,0x540010a9u,0xf9003341u,0xd1003c21u,
    0xd29c2b80u,0xf2a00060u,0xf81ff020u,0xfc007020u,0x9143ab62u,0xf9426842u,0x9143ab63u,0xf9426c63u,
    0x941c6871u,0xfc407000u,0xf85f03a1u,0x940000feu,0xf85f83a0u,0xb840b001u,0x8b1c8021u,0x6b16003fu,
    0x54000ee0u,0xb840b022u,0x8b1c8042u,0xaa0203e1u,0x910082c2u,0x9400008cu,0x94000073u,0xf85e03a1u,
    0x910082c2u,0x97f131cdu,0xf85f83a0u,0xb840b003u,0x8b1c8063u,0xf81f03a3u,0x6b16007fu,0x54000d20u,
    0xb841f061u,0x8b1c8021u,0x91411f70u,0xf943ba10u,0x6b10003fu,0x540005e1u,0xf85e83a4u,0xf9402361u,
    0xb8013081u,0xaa0403e2u,0x9143ab61u,0xf9427021u,0x942784d9u,0xf85e83a3u,0xb8013060u,0x385ff070u,
    0x385ff011u,0x8a500a30u,0xea5c821fu,0x54000040u,0x942781d0u,0xf85f03a0u,0xb843f004u,0x8b1c8084u,
    0xf81e03a4u,0x6b16009fu,0x54000061u,0xaa0303e0u,0x1400000cu,0xaa0303e2u,0x9143ab61u,0xf9427421u,
    0x942784c5u,0xf85e03b0u,0xa90041e0u,0xf85e03a0u,0xf9412364u,0xf841f002u,0xd63f0040u,0xf85e83a0u,
    0xf85f83a1u,0xb8433022u,0x8b1c8042u,0xb8413001u,0x8b1c8021u,0xf9402370u,0x6b10003fu,0x54000120u,
    0xaa0103f0u,0xaa0203e1u,0xaa1003e2u,0x97fad0a2u,0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,
    0x9143ab70u,0xf9427a10u,0xf90001f0u,0x97dae370u,0xd4200000u,0x942789bfu,0x9143ab69u,0xf9409129u,
    0x94278a5eu,0x9143ab69u,0xf940fd29u,0x94278a5bu,0x91424369u,0xf940a129u,0x94278a6cu,0x9143ab69u,
    0xf940f929u,0x94278a69u,0x9143ab69u,0xf940fd29u,0x94278a66u,0x9143ab69u,0xf9409129u,0x94278a63u,
    0x3c9f0de0u,0xf81f8de0u,0x9427879cu,0xaa0003e2u,0xf84085e0u,0x3cc105e0u,0x17ffff16u,0x3c9f0de0u,
    0x94278796u,0xaa0003e1u,0x3cc105e0u,0x17ffff21u,0x942789a0u,0x9427899fu,0x9427899eu,0x9143ab69u,
    0xf9409129u,0x94278a51u,0x3c9f0de0u,0x9427878bu,0xaa0003e1u,0x3cc105e0u,0x17ffff7du,0x94278995u,
    0x94278994u,
};
inline constexpr uint32_t arm[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10041efu,0xf81f83a1u,0xd2800041u,0x94278348u,0xaa0003e3u,0xf85f83a0u,
    0xf81f03a3u,0xb800f060u,0xaa0303e2u,0x9143ab61u,0xf9427c21u,0x94278431u,0xaa0003e1u,0xf85f03a0u,
    0xb8013001u,0xf85f83a0u,0xb8433002u,0x8b1c8042u,0xf9402370u,0x6b10005fu,0x54000120u,0xaa0103f0u,
    0xaa0203e1u,0xaa1003e2u,0x94169f29u,0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x9143ab69u,
    0xf9409129u,0x942789d6u,
};
// The original hero-interrupt call now takes pooled arguments in x4. Its
// fallthrough and incoming branch still execute the call; only branches to
// code strictly past that call need to advance over the two new instructions.
inline constexpr size_t kHeroInterrupt=243;
inline constexpr size_t kHeroArgs=2;
inline constexpr auto vertical_hero_args=[] {
    std::array<uint32_t,std::size(vertical)+kHeroArgs> shape{};
    for(size_t i=0;i<std::size(vertical);++i){
        auto w=vertical[i];
        if(i<kHeroInterrupt&&(w&0xff000010u)==0x54000000u
            &&int64_t(i)+(int32_t(w<<8)>>13)>int64_t(kHeroInterrupt))
            w+=kHeroArgs<<5;
        shape[i+(i>=kHeroInterrupt?kHeroArgs:0)]=w;
    }
    shape[kHeroInterrupt]=0x91400364u;   // add x4, pp, #pool page
    shape[kHeroInterrupt+1]=0xf9400084u; // ldr x4, [x4, #pool slot]
    return shape;
}();
inline constexpr uint32_t impact[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd100c1efu,0xf81f83b6u,0xf9402f60u,0x97fd3290u,0xf9402f70u,0xf9565f7eu,
    0xa90141feu,0xf9701f70u,0x91414f7eu,0xf94693deu,0xa90041feu,0xf94b5f64u,0x94073d12u,0xaa0003e1u,
    0xf81f03a1u,0x97fd31f5u,0xaa1603e0u,0x17fd31c5u,
};
}
inline std::optional<Plan> resolve(const auto& code){
    const Function *vertical=nullptr,*arm=nullptr;
    std::vector<const Function*> impacts;
    for(const auto& f:code.functions()){
        if(dismiss::matches(f,shapes::vertical)||dismiss::matches(f,shapes::vertical_hero_args)){
            if(vertical)return {};vertical=&f;
        }
        if(dismiss::matches(f,shapes::arm)){if(arm)return {};arm=&f;}
        // The impact wrapper differs across builds only in its shared-stub tail branch,
        // whose displacement follows the image layout once the long B is masked like a
        // BL. Structural shape matches alone are therefore ambiguous; the wrapper this
        // owner actually invokes is picked by the call linkage below, and the produced
        // plan records only vertical-internal offsets.
        if(dismiss::matches(f,shapes::impact))impacts.push_back(&f);
    }
    if(!vertical||!arm||impacts.empty())return {};
    const auto& b=vertical->words;const auto& a=arm->words;
    // Same animation field, and the two already guarded success/cancel arms
    // must use the same original Value.to implementation.
    const size_t cancel_value=b.size()==shapes::vertical_hero_args.size()?296+shapes::kHeroArgs:296;
    if(imm9(a[18])!=imm9(b[169])||!dismiss::call(*vertical,193)
        ||dismiss::call(*vertical,193)!=dismiss::call(*vertical,cancel_value))return {};
    Plan out;
    for(size_t i=1;i+4<b.size();++i){
        const auto to=dismiss::call(*vertical,i);
        const bool impact_call=std::any_of(impacts.begin(),impacts.end(),
            [&](const Function*f){return f->va==to;});
        if(to==arm->va){
            if(!ldx(b[i-1],29,1)||imm9(b[i-1])!=imm9(b[3])||!ldx(b[i+1],29,0)
                ||!ldw(b[i+2],0,1)||b[i+3]!=0x8b1c8021u||b[i+4]!=0x6b16003fu)return {};
            if(out.commit)return {};out.commit=vertical->va+uint32_t((i+1)*4);
        }
        if(impact_call){
            if(i<7||!ldx(b[i+1],29,0)||imm9(b[i+1])!=imm9(b[3]))return {};
            const size_t start=i-7;
            if((b[start]&0xffc003ffu)!=0x91400371u)return {};
            if(out.stock)return {};out.stock=vertical->va+uint32_t(start*4);
            // The Future result is immediately dead; skipping this one call
            // suppresses only the old close vibration, not task cleanup.
            out.after_stock=vertical->va+uint32_t((i+1)*4);
        }
    }
    if(!out.commit||!out.stock||out.stock>=out.commit)return {};
    return out;
}
}
