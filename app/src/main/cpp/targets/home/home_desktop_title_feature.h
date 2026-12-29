// SPDX-License-Identifier: AGPL-3.0-or-later
#pragma once
#include "home_feature_code.h"

namespace home_layout::features::desktop_title {
// Newer ShortcutIconWidget builds call GridController.titleHeight instead
// of loading the height from currentConfig. Keep the change inside the text
// builder; changing the shared getter would also resize unrelated controls.
struct ReturnedHeight {
    uint32_t owner, font, height, getter, config;
    int32_t font_field, widget_frame, font_frame, config_field, flag, height_frame, style_frame;
};

inline bool config_factory(const home_dynamic::Body& b) {
    using namespace home_dynamic;
    constexpr uint32_t pattern[]={0xa9bf79fd,0xaa0f03fd,0xd10021ef,0xf81f83a1,
        0x94000000,0xf85f83a1,0xb8007001,0x910082c1,0xb800b001,
        0xaa1d03ef,0xa8c179fd,0xd65f03c0};
    uint32_t pos=0;
    return b.size()==std::size(pattern) && unique(b,pattern,std::size(pattern),pos)
        && frame_slot(b,imm9(b[3])) && imm9(b[3])==imm9(b[5])
        && field(imm9(b[6])) && imm9(b[8])==imm9(b[6])+4;
}

inline bool height_getter(const home_dynamic::Body& b, uint32_t va, uint32_t controller) {
    using namespace home_dynamic;
    constexpr uint32_t tail[]={0x94000000,0xb846f001,0x8b1c8021,0xfc427020,
                                0xaa1d03ef,0xa8c179fd,0xd65f03c0};
    uint32_t pos=0,callee=0;
    return frame_size(b) && unique(b,tail,std::size(tail),pos)
        && pos/4+std::size(tail)==b.size() && target(b[pos/4],va+pos,callee)
        && callee==controller && field(imm9(b[pos/4+1])) && field(imm9(b[pos/4+3]));
}

inline std::optional<ReturnedHeight> match(const Code& code,const Function& fn,
                                            const Function& factory) {
    using namespace home_dynamic;
    const auto& b=fn.words;
    const auto& c=factory.words;
    if(c.size()!=12)return {};
    // Same widget and config discriminator as the original inline-height
    // builder, including the custom config flag and the alternate font source.
    constexpr uint32_t font[]={0x94000000,0xfc443000,0xf85f83a0,0xfc1983a0,
        0xb8417001,0x8b1c8021,0xb840b022,0x8b1c8042,0x372000a2,0xb8407022,0x8b1c8042};
    constexpr uint32_t height[]={0xfc5983a0,0xf85d83a2,0xf85d03a0,
        0x94000000,0xfc1903a0,0x94000000,0xaa0003e1,0x910082c0,
        0xf81b03a1,0xb8007020,0xf85d83a2,0xb800b022,0xfc5983a0};
    constexpr uint32_t lines[]={0x1e620200,0xfc5903a1,0x1e600822,0xf85e83a4,0xfc1983a2};
    uint32_t f=0,h=0,l=0,controller=0,getter=0;
    if(!frame_size(b)||!unique(b,font,std::size(font),f)
        ||!unique(b,height,std::size(height),h)||!unique(b,lines,std::size(lines),l)
        ||f+sizeof(font)>h||h+sizeof(height)>l)return {};
    const auto* a=b.data()+f/4;
    const auto* t=b.data()+h/4;
    const auto* last=b.data()+l/4;
    int32_t widget=0;
    if(!receiver_slot(b,1,widget)||imm9(a[2])!=widget||!field(imm9(a[1]))
        ||!field(imm9(a[4]))||imm9(a[6])!=imm9(c[8])||imm9(a[9])!=imm9(c[6])
        ||a[8]!=font[8]||!target(a[0],fn.va+f,controller)
        ||!target(t[3],fn.va+h+12,getter))return {};
    Body producer;
    if(!code.body(getter,producer)||!height_getter(producer,getter,controller))return {};
    // The stored result must feed the multiplication by the number of lines.
    // At t[9..12] the original font reload replaces d0. No calls or branches
    // are moved and the allocation on either side is left intact.
    const auto size=imm9(a[3]),box=imm9(t[4]),style=imm9(t[1]);
    if(imm9(t[0])!=size||imm9(t[12])!=size||imm9(last[4])!=size
        ||imm9(last[1])!=box||imm9(t[10])!=style
        ||t[9]!=height[9]||t[11]!=height[11])return {};
    const int32_t slots[]={widget,size,box,style,imm9(t[2]),imm9(t[8])};
    for(size_t i=0;i<std::size(slots);++i)
        if(!frame_slot(b,slots[i])||std::find(slots,slots+i,slots[i])!=slots+i)return {};
    return ReturnedHeight{fn.va,fn.va+f+4,fn.va+h+36,getter,factory.va,
        imm9(a[1]),widget,size,imm9(a[4]),imm9(a[6]),box,style};
}

inline std::optional<ReturnedHeight> resolve(const Code& code) {
    const Function* config=nullptr;
    for(const auto& fn:code.functions())if(config_factory(fn.words)) {
        if(config)return {};
        config=&fn;
    }
    if(!config)return {};
    std::optional<ReturnedHeight> result;
    for(const auto& fn:code.functions()) {
        if(fn.words.size()<29||fn.words.size()>0x4000/4)continue;
        if(auto hit=match(code,fn,*config)) {
            if(result)return {};
            result=hit;
        }
    }
    return result;
}
} // namespace home_layout::features::desktop_title
