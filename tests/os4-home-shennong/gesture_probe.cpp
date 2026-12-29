/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Read libapp_launcher.so from stdin as data. No ARM64 code is executed.
#include "home_gestures_os4.h"
#include "home_back_gesture.h"
#include <cassert>
#include <iostream>
#include <iterator>

static void check_regions(std::string& bytes) {
    using namespace home_layout;
    const auto image=elf_targets::parse(std::as_bytes(std::span(bytes)));
    assert(image);
    const auto core=resolve_back_gesture(*image);
    const auto win=resolve_back_window(*image);
    std::cout<<"back_core="<<bool(core)<<" back_window="<<bool(win)<<std::endl;
    assert(core&&win&&core->paired_screen==win->absolute_rect);
    for(auto pc:{core->splice,core->splice+16,core->splice+36,win->splice,win->splice+24}) {
        const auto at=image->file_offset(pc,4);
        assert(at);
        bytes[*at]^=1;
        if(pc>=win->splice&&pc<=win->splice+24)assert(!resolve_back_window(*image));
        else assert(!resolve_back_gesture(*image));
        bytes[*at]^=1;
    }
    if(win->absolute_rect) {
        for(auto pc:{core->splice,win->splice}) {
            const auto offset=image->file_offset(pc+80,16);
            assert(offset);
            auto old=bytes.substr(*offset,16);
            auto check_rejected=[&]{
                if(pc==core->splice)assert(!resolve_back_gesture(*image));
                else assert(!resolve_back_window(*image));
            };
            const uint32_t branch=0x17ffffed; // B to second word of the splice
            std::memcpy(bytes.data()+*offset,&branch,4);
            check_rejected();
            std::memcpy(bytes.data()+*offset,bytes.data()+*image->file_offset(pc,16),16);
            check_rejected();
            std::memcpy(bytes.data()+*offset,old.data(),16);
        }
        for(auto i:{5,48,49,58,95}) {
            const auto offset=image->file_offset(win->update+i*4,4);
            assert(offset);
            bytes[*offset]^=1;
            assert(!resolve_back_window(*image));
            bytes[*offset]^=1;
        }
    }
    BackGestureInputs stock{960,2400,1080,2400,480,10.f};
    for(unsigned side:{0u,1u}) {
        const auto nominal=back_window_rect(stock,side,{});
        const auto target=back_window_rect(stock,side,{80,150});
        assert(nominal&&target&&back_absolute_side(*nominal,1080)==side&&back_absolute_side(*target,1080)==side);
        assert(target->right-target->left==45&&target->top==480&&target->bottom==2400);
    }
    for(BackWindowRect rect:std::array<BackWindowRect,5>{{{1,2,12,20},{0,2,1080,20},{0,2,0,20},
                                                           {900,3,1081,20},{0,4,20,4}}})
        assert(!back_absolute_side(rect,1080));
    std::cout<<"back_screen="<<(core->paired_screen?"W26/W27":"W24/W28")
             <<" absolute_rect="<<win->absolute_rect<<" negative_controls=passed\n";
}

int main() {
    std::string image(std::istreambuf_iterator<char>(std::cin), {});
    check_regions(image);
    constexpr std::string_view old = " on_swipe_stop mid_state: mid_state_swipe_outward=";
    constexpr std::string_view current = "on_swipe_stop result: should_invoke_back=";
    const auto legacy = image.find(old), result = image.find(current);
    const auto resolve = [&] {
        return home_gestures::resolve(std::as_bytes(std::span(image)));
    };
    const auto targets = resolve();
    if (!targets) {
        std::cerr << "Gesture dispatch unresolved\n";
        return 1;
    }
    assert(targets->home && targets->back && targets->home != targets->back);
    for (auto stub : targets->imports) assert(stub);
    std::cout << (legacy == image.npos ? "result" : "legacy")
              << " home=0x" << std::hex << targets->home << " back=0x" << targets->back
              << " scene=0x" << targets->scene << " mode=" << std::dec << targets->home_mode << '\n';

    if (legacy != image.npos) {
        // S44 contains both log strings. Damage the newer one and confirm
        // that the old handler still resolves identically.
        if (result != image.npos) {
            image[result] ^= 1;
            const auto again = resolve();
            assert(again && again->home == targets->home && again->back == targets->back);
            image[result] ^= 1;
        }
    } else {
        assert(result != image.npos);
        image[result] ^= 1;
        assert(!resolve());
        image[result] ^= 1;
    }
    // An extra legacy marker in the wrong function must defeat both
    // ambiguous legacy lookup and fallback, even with a valid new marker.
    const auto other = image.find(" apply_touchable_region (local coords): left=");
    assert(other != image.npos && other + old.size() <= image.size());
    image.replace(other, old.size(), old);
    assert(!resolve());
    std::cout << "Gesture dispatch and negative controls passed\n";
}
