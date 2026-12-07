/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_feature_code.h"
#include <optional>
namespace home_layout::features {
struct FolderClosedSize { uint32_t owner=0,site=0; int32_t width_span=0,height_span=0,width_frame=0; };
// The closed-folder Size is built from two GridInfo lengths multiplied by the
// same scale and the metadata's two raw spans. It bypasses strategy geometry.
inline std::optional<FolderClosedSize> folder_closed_size(const Code& code) {
    using namespace home_dynamic;
    std::optional<FolderClosedSize> result;
    for(const auto& f:code.functions()) {
        const auto& b=f.words; if(!frame_size(b))continue;
        for(size_t i=3;i+11<b.size();++i) {
            if(!ldx(b[i],1,0)||b[i+1]!=0x9e620000u||b[i+2]!=0x1e600841u
                ||!std_(b[i+3],29,1)||!frame_slot(b,imm9(b[i+3])))continue;
            uint32_t allocator=0,header=0;Body stub;
            if(!target(b[i+4],f.va+uint32_t((i+4)*4),allocator)||!code.prefix(allocator,3,stub)
                ||!tag(stub,header)||((header>>8)&15)*16!=32
                ||!ldd(b[i+5],29,0)||b[i+6]!=0xfc007000u
                ||!ldd(b[i+7],29,0)||imm9(b[i+7])!=imm9(b[i+3])||b[i+8]!=0xfc00f000u
                ||b[i+9]!=0xaa1d03efu||b[i+10]!=0xa8c179fdu||b[i+11]!=0xd65f03c0u)continue;
            unsigned widths=0;int32_t span=0;
            for(size_t j=3;j+3<i;++j) {
                if(ldx(b[j],1,2)&&b[j+1]==0x9e620040u&&b[j+2]==0x1e600843u
                    &&std_(b[j+3],29,3)&&imm9(b[j+3])==imm9(b[i+5])) {++widths;span=imm9(b[j]);}
            }
            if(widths!=1||!field(span)||!field(imm9(b[i]))||span==imm9(b[i]))continue;
            // Both scalar products must originate at the same metadata field.
            unsigned metadata=0;int32_t meta=0;
            for(size_t j=3;j<i;++j)if(ldw(b[j],0,1)&&b[j+1]==0x8b1c8021u
                &&((j+2<i&&ldx(b[j+2],1,2)&&imm9(b[j+2])==span)
                    ||(j+2==i))) {
                if(metadata&&meta!=imm9(b[j])){metadata=0;break;}
                meta=imm9(b[j]);++metadata;
            }
            if(metadata!=2)continue;
            if(result)return {};
            result=FolderClosedSize{f.va,uint32_t(i*4),span,imm9(b[i]),imm9(b[i+5])};
        }
    }
    return result;
}
}
