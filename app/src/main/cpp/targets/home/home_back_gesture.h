/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_layout_elf_targets.h"
#include "tweaks/a64.h"
#include <algorithm>
#include <cstring>
#include <cmath>

namespace home_layout {
struct BackGestureConfig { int height = 60; int width = 100; };
constexpr int32_t kBackGestureMagic = 0x48434231;
template<class Read> bool read_back_gesture(Read read, BackGestureConfig &out, bool optional = true) {
    out = {};
    int32_t magic = 0, height = 0, width = 0;
    if (!read(magic)) return optional;
    if (magic != kBackGestureMagic || !read(height) || !read(width)
        || height < 10 || height > 100 || width < 100 || width > 400) return false;
    out = {height, width}; return true;
}
struct BackGestureShape {
    uint64_t entry = 0;
    uint32_t left = 0, right = 0, screen = 0;
    uint64_t splice = 0;
    bool paired_screen = false;
};
// STP Wt,Wt2,[X19,#imm]: offsets come from the running image, not a ROM profile.
inline std::optional<uint32_t> back_pair(uint32_t word, unsigned first, unsigned second) {
    if ((word & 0xffc003ffu) != (0x29000260u | first) || ((word >> 10) & 31) != second) return {};
    const unsigned offset = (word >> 15) & 127;
    if (offset & 64) return {};
    return offset * 4;
}
inline bool back_splice_safe(const elf_targets::Image& image,const unwind::FunctionBounds& fn,
                             uint64_t at) {
    if(fn.end>UINT32_MAX||at<fn.begin||at+16>fn.end||fn.end-fn.begin>0x1800)return false;
    unsigned hits=0;
    for(auto pc=fn.begin;pc+4<=fn.end;pc+=4) {
        const auto word=image.word(pc);
        if(!word)return false;
        uint32_t target=0;
        if(home_layout_engine::a64::DecodeBranch(*word,uint32_t(pc),&target)
            &&target>at&&target<at+16)return false;
        if(*word==image.word(at)&&pc+16<=fn.end&&image.word(pc+4)==image.word(at+4)
            &&image.word(pc+8)==image.word(at+8)&&image.word(pc+12)==image.word(at+12))++hits;
    }
    return hits==1;
}
inline std::optional<BackGestureShape> back_shape(const elf_targets::Image &image,
    const unwind::FunctionBounds &function) {
    const auto size = function.end - function.begin;
    if (size < 0x300 || size > 0x1800) return {};
    bool receiver = false, paired = false;
    std::optional<uint32_t> screen;
    std::optional<BackGestureShape> result;
    for (auto at = function.begin; at + 4 <= function.end; at += 4) {
        const auto w = image.word(at); if (!w) return {};
        if (at - function.begin < 0x60 && *w == 0xaa0003f3u) receiver = true;
        if (auto p = back_pair(*w,24,28)) { if (screen) return {}; screen = p; }
        if (auto p = back_pair(*w,26,27)) {
            if (screen || at < function.begin + 36*4
                || image.word(at-36*4)!=0x29466ffau // LDP W26,W27,[SP,#48]
                || image.word(at-28*4)!=0x2901effau) return {};
            screen=p; paired=true;
        }
        // Native width computation and the four stores defining two Rects.
        if (at + 44 > function.end || *w != 0x1e2202c0u) continue; // SCVTF S0,W22
        std::array<uint32_t,9> ws{};
        for (unsigned i=0;i<9;++i) {auto v=image.word(at+i*4); if(!v)return {}; ws[i]=*v;}
        auto left = back_pair(ws[2],31,8), rb = back_pair(ws[4],paired?26:24,21);
        auto lb = back_pair(ws[8],9,21);
        // Last right-top store lies two instructions beyond this window.
        auto sub=image.word(at+36), store=image.word(at+40);
        auto right=store ? back_pair(*store,9,8) : std::nullopt;
        if (!left || !right || !rb || !lb || !sub || *sub != (paired?0x4b090349u:0x4b090309u)
            || *rb != *right+8 || *lb != *left+8 || *right != *left+16
            || ws[1]!=0x52a86409u || ws[3]!=0x1e270121u
            || ws[5]!=0x1e200900u || ws[6]!=0x1e211800u || ws[7]!=0x1e380009u) continue;
        if(result) return {};
        if(paired && (image.word(at-16)!=0x4b170368u || image.word(at-12)!=0x0b487d09u
            || image.word(at-8)!=0x13017d28u || image.word(at-4)!=0x0b8906f5u))return {};
        result=BackGestureShape{function.begin,*left,*right,0,at,paired};
    }
    if (!receiver || !screen || !result || *screen + 8 > result->left || result->paired_screen!=paired) return {};
    if(paired&&!back_splice_safe(image,function,result->splice))return {};
    result->screen = *screen; return result;
}
inline std::optional<BackGestureShape> resolve_back_gesture(const elf_targets::Image &image) {
    std::optional<BackGestureShape> result;
    for (const char *label : {"update_home_region home_region: ", "update_region is_fold_or_pad: "}) {
        const auto literal=elf_targets::unique_literal(image,label);
        if(!literal) continue;
        const auto fn=elf_targets::unique_function(image,*literal);
        if(!fn) return {};
        const auto shape=back_shape(image,*fn); if(!shape)return {};
        if(result && result->entry!=shape->entry)return {};
        result=shape;
    }
    return result;
}

inline std::optional<BackGestureShape> resolve_back_gesture(std::span<const std::byte> bytes) {
    const auto image = elf_targets::parse(bytes);
    return image ? resolve_back_gesture(*image) : std::nullopt;
}

struct BackWindowShape {
    uint64_t apply=0,update=0,splice=0;
    uint32_t rect_sp=0,side_field=0;
    bool absolute_rect=false;
};
struct BackWindowRect { int32_t left,top,right,bottom; bool operator==(const BackWindowRect &)const=default; };
// In newer launchers X20 is a lock identity, not a window pointer. Never
// dereference it. Recover side only from an unambiguous absolute edge Rect.
inline std::optional<unsigned> back_absolute_side(BackWindowRect rect,int32_t width) {
    if(width<=0||width>32768||rect.left<0||rect.right>width||rect.left>=rect.right
        ||rect.right-rect.left>width/2||rect.top<0||rect.top>=rect.bottom)return {};
    if(rect.left==0)return 0;
    if(rect.right==width)return 1;
    return {};
}
inline bool back_update_pair(const elf_targets::Image& image,uint64_t update) {
    // Validate both original call sites. The same caller passes W0=0/1 and
    // X1=SP/SP+16 to the manager after copying a contiguous pair of Rects.
    unsigned hits=0;
    for(const auto& seg:image.segments) {
        if(seg.type!=nhk::elf::kProgramTypeLoad||!(seg.flags&nhk::elf::kFlagExecute)
            || !nhk::in_image(image.bytes.size(),seg.offset,seg.filesz))continue;
        for(uint64_t i=0;i+24<=seg.filesz;i+=4) {
            if(nhk::load_le32(image.bytes.data()+seg.offset+i)!=0x910003e1u)continue;
            const uint64_t at=seg.vaddr+i;
            auto call=[&](uint64_t pc){
                const auto bl=image.word(pc);
                return bl&&(*bl&0xfc000000u)==0x94000000u&&int64_t(pc)+(int32_t(*bl<<6)>>4)==int64_t(update);
            };
            if(image.word(at+4)!=0x2a1f03e0u||!call(at+8)||image.word(at+12)!=0x910043e1u
                ||image.word(at+16)!=0x52800020u||!call(at+20))continue;
            const auto fn=image.bounds(at);
            if(!fn||at<fn->begin+36*4||at+24>fn->end
                ||image.word(at-36*4)!=0x910962c8u||image.word(at-35*4)!=0x9109a2c9u
                ||image.word(at-34*4)!=0x3dc00100u||image.word(at-33*4)!=0x3dc00121u
                ||image.word(at-30*4)!=0xad0007e0u)return false;
            ++hits;
        }
    }
    return hits==1;
}
inline bool back_absolute_window(const elf_targets::Image& image,const unwind::FunctionBounds& apply,
                                 const unwind::FunctionBounds& update) {
    if(apply.end-apply.begin<184*4||update.end-update.begin<117*4)return false;
    // Match receiver, width, absolute Rect copy through the read lock, release
    // before the splice, and exact local bounds prepared for set_insets.
    constexpr uint32_t prefix[]={
        0xd10583ff,0xa9127bfd,0xf9009bfc,0xa91457f6,0xa9154ff4,0x910483fd,0xf9402016,0xb9000fe1,
        0x910042c8,0xc8dffd08,0xf100091f,0x54001401,0xf9402815,0x2a0103f3,0xf9400aa8,0x910042b4,
        0xb100451f,0x54001488,0x37181468,0xc85ffe89,0xeb08013f,0x540013e1,0x91004108,0xc8097e88,
        0x350013a9,0x3cc182a0,0x910243f5,0x3d8007e0,0xc85f7e88,0xd1004109,0xc80afe89,0x35ffffaa,
        0x928001a9,0x8a090108,0xf100491f,0x540011c0,0xb9401be8,0xb94013e9,0x4b090108,0x7100051f,
        0xb9002fe8,0x540007ab,0x6b13011f,0x5400076c,0xb94017e8,0xb9401fe9,0x9100e3e0,0xd101e3a1,
        0x52800082,0x29064fff,0x293123bf,0x293227b3,0x52800093};
    for(unsigned i=0;i<std::size(prefix);++i)if(image.word(apply.begin+i*4)!=prefix[i])return false;
    const auto u=[&](unsigned i){return image.word(update.begin+i*4);};
    const auto bl=u(95);
    return u(5)==0xaa0103f4u&&u(8)==0xf9403016u&&u(10)==0xaa0003f3u
        &&u(48)==0x3dc00280u&&u(49)==0x3c8182c0u&&u(55)==0xb9400a89u&&u(56)==0xb940028au
        &&u(58)==0x4b0a0134u&&u(60)==0xb9010a74u&&u(91)==0xf9405668u&&u(92)==0x91004260u
        &&u(93)==0x91004108u&&u(94)==0x88dffd01u&&bl&&(*bl&0xfc000000u)==0x94000000u
        &&int64_t(update.begin+95*4)+(int32_t(*bl<<6)>>4)==int64_t(apply.begin)
        &&back_splice_safe(image,apply,apply.begin+36*4)&&back_update_pair(image,update.begin);
}
inline std::optional<BackWindowShape> resolve_back_window(const elf_targets::Image &image) {
    auto owner=[&](const char *text){auto l=elf_targets::unique_literal(image,text);
        return l?elf_targets::unique_function(image,*l):std::optional<unwind::FunctionBounds>{};};
    const auto apply=owner(" apply_touchable_region (local coords): left="),update=owner(" update_valid_gesture_region: ");
    if(!apply||!update)return {};
    bool input=false,copy=false,width=false,call=false;
    for(auto at=update->begin;at+8<=update->end;at+=4){auto a=image.word(at),b=image.word(at+4);if(!a||!b)return {};
        if(at-update->begin<0x40&&*a==0xaa0103f4u)input=true;
        if(*a==0x3dc00280u&&(*b&0xffe00fffu)==0x3c8002c0u)copy=true;
        if(*a==0xb9400a89u&&*b==0xb940028au)width=true;
        if((*a&0xfc000000u)==0x94000000u){int64_t delta=int64_t(int32_t(*a<<6))>>4;
            if(uint64_t(int64_t(at)+delta)==apply->begin)call=true;}
    }
    if(!input||!copy||!width||!call)return {};
    if(back_absolute_window(image,*apply,*update))
        return BackWindowShape{apply->begin,update->begin,apply->begin+36*4,16,0,true};
    bool receiver=false,param=false;std::optional<BackWindowShape> result;
    for(auto at=apply->begin;at+40<=apply->end;at+=4){auto a=image.word(at);if(!a)return {};
        if(at-apply->begin<0x60&&*a==0xaa0003f4u)receiver=true;
        if(at-apply->begin<0x60&&*a==0x2a0103f3u)param=true;
        if(*a!=0xb9401be8u)continue; // LDR W8,[SP,#24], right of copied Rect
        std::array<uint32_t,10> w{};for(unsigned i=0;i<10;++i){auto v=image.word(at+i*4);if(!v)return {};w[i]=*v;}
        if(w[1]!=0xb94013e9u||w[2]!=0x4b090108u||w[3]!=0x7100051fu
            ||w[4]!=0xb9002fe8u||w[6]!=0x6b080269u||(w[8]&0xffc003ffu)!=0x3940028au)continue;
        if(result){return {};}result=BackWindowShape{apply->begin,update->begin,at,16,(w[8]>>10)&4095};
    }
    return receiver&&param?result:std::nullopt;
}
inline std::optional<BackWindowShape> resolve_back_window(std::span<const std::byte> bytes) {
    const auto image = elf_targets::parse(bytes);
    return image ? resolve_back_window(*image) : std::nullopt;
}

struct BackGestureInputs {
    int32_t top, bottom, screen_width, screen_height, density;
    float width_dp;
    bool operator==(const BackGestureInputs &) const = default;
};

inline std::optional<int32_t> back_width_pixels(const BackGestureInputs &input) {
    if (input.density <= 0 || input.density > 4096) return {};
    const float pixels = input.width_dp * static_cast<float>(input.density) / 160.0f;
    if (!(pixels >= 1.0f && pixels < 32769.0f)) return {};
    return static_cast<int32_t>(pixels);
}

inline std::optional<BackGestureInputs> back_gesture_geometry(BackGestureInputs input,
                                                             BackGestureConfig config) {
    const auto width = back_width_pixels(input);
    const auto w = input.screen_width;
    const auto h = input.screen_height;
    if (w <= 0 || h <= 0 || w > 32768 || h > 32768 || input.top < 0
        || input.bottom > h || input.top >= input.bottom || !width || *width > w / 2
        || config.height < 10 || config.height > 100
        || config.width < 100 || config.width > 400) return {};
    if (config.width != 100) {
        const float cap = (w / 2) * 160.0f / input.density;
        input.width_dp = std::min(input.width_dp * (config.width / 100.0f), cap);
        if (const auto pixels = back_width_pixels(input); pixels && *pixels > w / 2) {
            input.width_dp = std::nextafter(input.width_dp, 0.0f);
        }
    }
    if (config.height != 60) {
        const auto length = std::max(1, h * config.height / 100);
        if (h >= w) {
            input.top = std::max(0, input.bottom - length);
        } else {
            const auto center = (input.top + input.bottom) / 2;
            input.top = std::clamp(center - length / 2, 0, h - length);
            input.bottom = input.top + length;
        }
    }
    return input;
}

inline std::optional<BackWindowRect> back_window_rect(const BackGestureInputs &stock,
                                                     unsigned side, BackGestureConfig config) {
    const auto target = back_gesture_geometry(stock, config);
    if (!target || side > 1) return {};
    const auto span = back_width_pixels(*target);
    if (!span) return {};
    const auto w = target->screen_width;
    return side == 0 ? BackWindowRect{0, target->top, *span, target->bottom}
                     : BackWindowRect{w - *span, target->top, w, target->bottom};
}

inline bool adjust_back_gesture_inputs(BackGestureInputs &input, BackGestureConfig config) {
    if (config.height == 60 && config.width == 100) return false;
    const auto target = back_gesture_geometry(input, config);
    if (!target) return false;
    input = *target;
    return true;
}
} // namespace home_layout
