/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_dynamic_layout.h"
#include <vector>

namespace home_layout::features {
// Caption text sites, proved from the installed instructions of a builder the
// Dock-title contract already identified. Every offset is an output: the frame
// slots, object fields and branch operands belong to the installed image.
//
// These live in their own header on purpose. The hooks translation unit declares
// an unsigned imm9() for its raw field walks, which hides the signed decoder from
// any unqualified call there; a frame slot decoded that way is a positive number
// and silently matches nothing. Inside this namespace the signed decoder is the
// only imm9 in scope.

// The builder loads a double font size out of the object its own getter returned
// and caches it in a frame local, then reads the custom-config flag that separates
// the desktop and drawer captions.
inline bool title_font_producer(const std::vector<uint32_t>& b,uint32_t va,size_t i) {
    using namespace home_dynamic;
    uint32_t getter=0;
    return i>=1&&i+7<b.size()
        &&ldd(b[i],0,0)&&ldx(b[i+1],29,0)&&std_(b[i+2],29,0)
        &&ldw(b[i+3],0,1)&&b[i+4]==0x8b1c8021u
        &&ldw(b[i+5],1,2)&&b[i+6]==0x8b1c8042u
        &&(b[i+7]&0xfff8001fu)==0x37200002u
        &&target(b[i-1],va+uint32_t((i-1)*4),getter)
        &&field(imm9(b[i]))&&field(imm9(b[i+3]))&&field(imm9(b[i+5]))
        &&frame_slot(b,imm9(b[i+1]))&&frame_slot(b,imm9(b[i+2]));
}

// Some builds cache a line-box height of their own next to the font.
inline bool title_stored_height(const std::vector<uint32_t>& b,size_t i) {
    using namespace home_dynamic;
    return i+4<b.size()&&ldw(b[i],0,1)&&b[i+1]==0x8b1c8021u&&ldd(b[i+2],1,0)
        &&std_(b[i+3],29,0)&&field(imm9(b[i]))&&field(imm9(b[i+2]))
        &&frame_slot(b,imm9(b[i+3]));
}

// Others reload the selected font and ask a stock getter for the line box. That
// getter never reads the font argument, so its result needs its own scaling.
inline bool title_font_consumer(const std::vector<uint32_t>& b,uint32_t va,size_t i,int32_t font_frame) {
    using namespace home_dynamic;
    uint32_t callee=0;
    return i+4<b.size()&&ldd(b[i],29,0)&&imm9(b[i])==font_frame
        &&ldx(b[i+1],29,2)&&ldx(b[i+2],29,0)
        &&target(b[i+3],va+uint32_t((i+3)*4),callee)
        &&std_(b[i+4],29,0)&&frame_slot(b,imm9(b[i+4]))&&imm9(b[i+4])!=font_frame;
}

// The allocation initialiser that follows the getter: a call-free window whose
// own frame slot and object field are read here, never written down.
inline bool title_box_window(const std::vector<uint32_t>& b,size_t k) {
    using namespace home_dynamic;
    return k+4<=b.size()&&b[k]==0xaa0003e1u&&b[k+1]==0x910082c0u
        &&stx(b[k+2],29,1)&&frame_slot(b,imm9(b[k+2]))
        &&mem(b[k+3],0xb8000000u,1,0)&&field(imm9(b[k+3]));
}

// Anything that leaves the straight-line run. A Dart BL is not one: it returns.
inline bool title_control_transfer(uint32_t w) {
    return (w&0xfc000000u)==0x14000000u||(w&0xff000010u)==0x54000000u
        ||(w&0x7e000000u)==0x34000000u||(w&0x7e000000u)==0x36000000u
        ||(w&0xfffffc1fu)==0xd65f0000u||(w&0xfffffc1fu)==0xd61f0000u
        ||(w&0xfffffc1fu)==0xd63f0000u;
}
inline bool title_window_calls(const std::vector<uint32_t>& b,uint32_t va,size_t k) {
    uint32_t callee=0;
    for(size_t j=k;j<k+4;++j)
        if(home_dynamic::target(b[j],va+uint32_t(j*4),callee))return true;
    return false;
}
} // namespace home_layout::features