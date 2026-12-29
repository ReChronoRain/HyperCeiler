/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Isolate the plan selector. The linked test has no runtime hook backend.
#include "home_startup.cpp"
#include "home_binding_retry.h"
#include "home_first_render.h"
#include <array>
#include <cassert>
#include <fstream>
#include <iostream>
#include <vector>

using namespace home_startup;

static void check_icon_percent() {
    using namespace home_layout;
    static_assert(kIconPercentMagic==0x48434950 && kIconPercentCapability==2048);
    // Upper ends of the legacy Java encoder's buckets, starting at 0x63.
    constexpr int last[]={60,64,67,70,73,76,79,82,85,89,92,95,98,103,109,115,121,128,134,140};
    auto decode=[](std::span<const int32_t> wire,int enabled,int code,int& value) {
        size_t cursor=0;
        return read_icon_percent([&](int32_t& word){
            if(cursor>=wire.size())return false;
            word=wire[cursor++];
            return true;
        },enabled,code,value);
    };
    for(int percent=60;percent<=140;++percent) {
        const int code=0x63+int(std::lower_bound(std::begin(last),std::end(last),percent)-std::begin(last));
        const int32_t wire[]={kIconPercentMagic,percent};
        for(int candidate=0;candidate<256;++candidate) {
            int value=-1;
            assert(decode(wire,1,candidate,value)==(candidate==code));
            assert(value==(candidate==code ? percent : -1));
        }
        TweaksConfig t;
        t.icon_scale_code=code;
        assert(!decode(wire,0,code,t.icon_scale_percent));
        t.icon_scale_enabled=true;
        assert(decode(wire,1,code,t.icon_scale_percent));
        assert(icon_render_factor(t,0.8125)==percent/100.0);
        t.icon_scale_enabled=false;
        assert(icon_render_factor(t,0.8125)==1.0);
    }
    TweaksConfig a,b;
    a.icon_scale_enabled=b.icon_scale_enabled=true;
    a.icon_scale_percent=99;b.icon_scale_percent=103;
    assert(a.icon_scale_code==b.icon_scale_code && a!=b);
    assert(icon_render_factor(a,1.0)==0.99 && icon_render_factor(b,1.0)==1.03);
    const int32_t legacy[]={kIconPercentMagic,0};
    a.icon_scale_code=0x6a;
    assert(decode(legacy,1,0x6a,a.icon_scale_percent));
    assert(icon_render_factor(a,0.8125)==0.8125);
    int value=-1;
    assert(!decode({},1,0x70,value));
    assert(!decode(std::span(legacy).first(1),1,0x70,value));
    for(int raw:{-1,59,141,256,INT32_MAX,INT32_MIN}) {
        const int32_t bad[]={kIconPercentMagic,raw};
        assert(!decode(bad,1,0x70,value));
    }
    const int32_t wrong[]={kIconPercentMagic^1,100};
    assert(!decode(wrong,1,0x70,value));
    assert(!decode(legacy,2,0x70,value));
    assert(!decode(legacy,1,256,value));
    assert(!decode(legacy,1,-1,value));
    assert(value==-1 && decode(legacy,0,0x70,value) && value==0);
    std::cout<<"icon_percent=81 legacy_code_pairs=20736 malformed_and_same_code_updates=passed\n";
}

static void check_first_render_safety() {
    // Never reuse another entry from the same container or an incomplete read.
    {
        struct Entry {
            std::string path;
            uint64_t view_begin, view_end, load_base;
            std::vector<std::byte> bytes;
        };
        using home_layout::same_first_render_image;
        const Entry image{"home.apk", 128, 160, 4096, std::vector<std::byte>(32)};
        auto other = image;
        assert(same_first_render_image(other, image));
        other.path = "split.apk";
        assert(!same_first_render_image(other, image));
        for (auto member : {&Entry::view_begin, &Entry::view_end, &Entry::load_base}) {
            other = image;
            ++(other.*member);
            assert(!same_first_render_image(other, image));
        }
        for (auto size : {0, 31, 33}) {
            other = image;
            other.bytes.resize(size);
            assert(!same_first_render_image(other, image));
        }
        other.view_end = other.view_begin;
        other.bytes.clear();
        assert(!same_first_render_image(other, other));
    }
    // Present icon dimensions, then cached widgets, then progress overlays.
    // Failures stop the sequence. Incomplete or mixed orders stay unsplit.
    for (size_t builders : {1u, 23u, 25u, 64u}) {
        std::vector<size_t> slots{2,3,4,5,6,7,11,12,13,14};
        for (size_t i=0; i<builders; ++i) slots.push_back(20+i);
        for (int fail : {0,1,2,3}) {
            std::vector<int> events;
            const bool result=home_layout::install_scale_order(slots,true,2,11,20,builders,{},{},
                [&](auto group) {
                    const int phase=group.front()==2 ? 1 : group.front()==20 ? 2 : 3;
                    assert(group.data()==slots.data()+(phase==1 ? 0 : phase==2 ? 10 : 6));
                    assert(group.size()==(phase==1 ? 6 : phase==2 ? builders : 4));
                    events.push_back(phase);
                    return phase!=fail;
                },[&]{ events.push_back(4); },[&]{ events.push_back(5); },[]{assert(false);});
            assert(result==(fail==0));
            assert(events==(fail==1 ? std::vector<int>{1} : fail==2 ? std::vector<int>{1,4,2}
                : std::vector<int>{1,4,2,5,3}));
        }
        auto unsplit=[&](const auto& input,size_t count) {
            int calls=0;
            assert(home_layout::install_scale_order(input,true,2,11,20,count,{},{},
                [&](auto part){++calls;return part.size()==input.size();},
                []{assert(false);},[]{assert(false);},[]{assert(false);}));
            assert(calls==1);
        };
        unsplit(slots,0);
        unsplit(slots,builders+1);
        auto reordered=slots;
        std::swap(reordered[6],reordered.back());
        unsplit(reordered,builders);
        for (size_t i=0; i<slots.size(); ++i) {
            auto copy=slots;
            copy[i]=100;
            unsplit(copy,builders);
            copy.erase(copy.begin()+i);
            unsplit(copy,builders);
        }
    }
    // Fold the two legacy folder scales into the schedule only for a fully
    // recognized plan. Missing, extra or shuffled entries keep the original order.
    for (size_t builders : {1u, 23u, 25u, 64u}) {
        constexpr size_t folders[]={90,91,95,100,101,102,103,104,105,110,111};
        constexpr size_t tail[]={120,121,130};
        std::vector<size_t> slots{2,3,4,5,6,7,11,12,13,14};
        slots.insert(slots.end(),std::begin(folders),std::end(folders));
        for(size_t i=20;i<20+builders;++i)slots.push_back(i);
        slots.insert(slots.end(),std::begin(tail),std::end(tail));
        const size_t starts[]={0,10,21,14,6,21+builders};
        const size_t lengths[]={6,4,builders,7,4,3};
        for(size_t fail=0;fail<=std::size(starts);++fail) {
            std::vector<size_t> installed,published;
            size_t step=0;
            const bool ok=home_layout::install_scale_order(slots,true,2,11,20,builders,folders,tail,
                [&](auto part){
                    assert(step<std::size(starts) && part.data()==slots.data()+starts[step]);
                    assert(part.size()==lengths[step]);
                    assert(published.size()==std::min<size_t>(step,3));
                    installed.insert(installed.end(),part.begin(),part.end());
                    return ++step!=fail;
                },[&]{published.push_back(1);},[&]{published.push_back(3);},[&]{published.push_back(2);});
            assert(ok==(fail==0) && step==(fail ? fail : std::size(starts)));
            assert(published.size()==(fail && fail<=3 ? fail-1 : 3));
            for(size_t i=0;i<published.size();++i)assert(published[i]==i+1);
            if(!fail)assert(std::is_permutation(slots.begin(),slots.end(),installed.begin(),installed.end()));
        }
        auto unsplit=[&](auto input){
            int calls=0;
            auto refuse=[]{assert(false);};
            assert(home_layout::install_scale_order(input,true,2,11,20,builders,folders,tail,
                [&](auto group){++calls;return group.size()==input.size();},refuse,refuse,refuse));
            assert(calls==1);
        };
        for(size_t i=0;i<slots.size();++i) {
            auto changed=slots;
            changed[i]=999;
            unsplit(changed);
            changed.erase(changed.begin()+i);
            unsplit(changed);
        }
        auto shuffled=slots;
        std::swap(shuffled[13],shuffled[14]);
        unsplit(shuffled);
        // A future folder plan cannot be split based on its length alone.
        auto shorter=slots;
        shorter.erase(shorter.begin()+20);
        auto refuse=[]{assert(false);};
        assert(home_layout::install_scale_order(shorter,true,2,11,20,builders,
            std::span(folders).first(10),tail,
            [&](auto part){return part.size()==shorter.size();},refuse,refuse,refuse));
        // Stock icons must neither delay dimensions nor publish an empty bank.
        auto stock=[&](const auto& input, auto ensure, auto widgets, auto dims) {
            return home_layout::install_scale_order(input,false,2,11,20,builders,
                folders,tail,ensure,refuse,widgets,dims);
        };
        assert(stock(slots,[&](auto part){return part.size()==slots.size();},refuse,refuse));
        std::vector<size_t> plain(slots.begin()+10,slots.end());
        const size_t offsets[]={0,11,4,11+builders};
        const size_t sizes[]={4,builders,7,3};
        for(size_t fail=0;fail<=std::size(sizes);++fail){
            size_t step=0,live=0;
            const bool ok=stock(plain,[&](auto part){
                assert(step<std::size(offsets) && part.data()==plain.data()+offsets[step]);
                assert(part.size()==sizes[step] && live==std::min<size_t>(step,2));
                return ++step!=fail;
            },[&]{assert(live==1);live=2;},[&]{assert(!live);live=1;});
            assert(ok==(fail==0) && step==(fail ? fail : std::size(sizes)));
            assert(live==(fail && fail<=2 ? fail-1 : 2));
        }
        for(size_t i=0;i<plain.size();++i){
            auto changed=plain;
            changed[i]=200;
            size_t calls=0;
            assert(stock(changed,[&](auto part){++calls;return part.size()==changed.size();},refuse,refuse));
            assert(calls==1);
        }
        slots.push_back(101);
        unsplit(slots);
    }
    // A normal worker must not activate disabled icon sites found by discovery.
    // The same worker still owns the sites after a hot switch back to stock.
    {
        struct Slot { bool address=true, registered=false, backend_owned=false, pending=false; };
        std::array<Slot,13> slots{};
        std::vector<size_t> planned{0};
        auto append=[&](bool requested) {
            const auto pending=[](const Slot& s){return s.pending;};
            auto added=home_layout::append_icon_slots(slots,planned,1,6,requested,pending);
            return added+home_layout::append_icon_slots(slots,planned,9,4,requested,pending);
        };
        assert(append(false)==0 && planned.size()==1);
        slots[1].registered=true;
        slots[5].backend_owned=true;
        slots[12].pending=true;
        assert(append(false)==3 && (planned==std::vector<size_t>{0,1,5,12}));
        slots[9].address=false;
        assert(append(true)==6 && planned.size()==10);
        assert(append(true)==0 && append(false)==0 && planned.size()==10);
        slots[9].address=true;
        assert(append(false)==0);
        assert(append(true)==1 && planned.back()==9);
        assert(append(false)==0 && planned.size()==11);
    }
    // Independent icons and widgets can share a narrow pass.
    // A neutral value on any enabled knob still counts as a request.
    for (bool icon : {false,true}) for (bool widget : {false,true}) {
        using home_layout::first_render_scale;
        using home_layout::EarlyScale;
        home_layout::Config c{};
        assert(first_render_scale(c)==EarlyScale::none);
        if (!icon && !widget) continue;
        c.object_scales[2]={widget,70};
        c.tweaks.icon_scale_enabled=icon;
        assert(home_layout::early_icons(first_render_scale(c))==icon);
        assert(home_layout::early_widgets(first_render_scale(c))==widget);
        if (icon && widget) assert(first_render_scale(c)==EarlyScale::icon_and_widget);
        int order=0;
        home_layout::publish_during_discovery(c,[&]{order=order*10+1;},[&]{order=order*10+2;});
        assert(order==21);
        for (auto& knob : c.knobs) {
            knob.enabled=true;
            assert(first_render_scale(c)==EarlyScale::none);
            knob.enabled=false;
        }
        for (size_t i=0; i<c.object_scales.size(); ++i) {
            if (i==2) continue;
            c.object_scales[i].enabled=true;
            const auto plan=first_render_scale(c);
            assert(plan==(widget && i<2 ? EarlyScale::with_folders : EarlyScale::none));
            assert(!home_layout::early_icons(plan) && !home_layout::early_widgets(plan));
            c.object_scales[i].enabled=false;
        }
        for (auto* flag : {&c.grid_enabled,&c.tweaks.hotseat_unlimited,
                &c.tweaks.folder_enabled,&c.tweaks.pad_enabled,&c.tweaks.fold_enabled,
                &c.drawer_hide_search,&c.dock_show_title,&c.folder_auto_close,&c.widget_allow_move,
                &c.tweaks.recents_hide_clear,&c.tweaks.recents_no_clear,
                &c.tweaks.animation_open_enabled,&c.tweaks.animation_recents_enabled}) {
            if (*flag) continue;
            *flag=true;
            assert(first_render_scale(c)==EarlyScale::none);
            *flag=false;
        }
        for (auto *flag : {&c.folder.full_width,&c.folder.title_center,&c.folder.padding_enabled}) {
            *flag=1;
            assert(first_render_scale(c)==EarlyScale::none);
            *flag=0;
        }
        c.dock_horizontal=8;
        assert(first_render_scale(c)==EarlyScale::none && !home_layout::inset_only_first_render(c));
        c.dock_horizontal=0;
        c.title_custom_labels.emplace_back();
        assert(first_render_scale(c)==EarlyScale::none);
    }
    for (bool icon : {false,true}) {
        home_layout::Config c{};
        c.tweaks.icon_scale_enabled=icon;
        for (size_t i=0;i<3;++i)c.object_scales[i]={true,80};
        assert(home_layout::first_render_scale(c)==home_layout::EarlyScale::with_folders);
        int order=0;
        home_layout::publish_during_discovery(c,[&]{order=order*10+1;},[&]{order=order*10+2;});
        assert(order==21);
        for (auto* flag : {&c.object_scales[3].enabled,&c.object_scales[4].enabled,
                           &c.grid_enabled,&c.knobs[1].enabled,&c.tweaks.animation_open_enabled}) {
            *flag=true;
            assert(home_layout::first_render_scale(c)==home_layout::EarlyScale::none);
            *flag=false;
        }
    }
    // Mixed layouts use the same complete folder scan. Install the inset
    // groups first, then publish each complete scale family exactly once.
    for (unsigned mask=1;mask<8;++mask) for (bool icons : {false,true}) {
        home_layout::Config c{};
        c.tweaks.icon_scale_enabled=icons;
        c.object_scales[0]={true,80};
        c.object_scales[2]={true,70};
        c.knobs[2].enabled=mask&1;
        c.dock_horizontal=(mask&2) ? -8 : 0;
        c.knobs[0].enabled=mask&4; // enabled neutral bottom margin
        const auto requested=home_layout::requested_insets(c);
        assert(home_layout::first_render_scale(c)==home_layout::EarlyScale::with_folders);
        assert(!home_layout::inset_only_first_render(c));
        for (auto i : {1u,5u,6u,7u}) {
            c.knobs[i].enabled=true;
            assert(home_layout::first_render_scale(c)==home_layout::EarlyScale::none);
            c.knobs[i].enabled=false;
        }
        constexpr size_t folders[]={90,91,95,100,101,102,103,104,105,110,111};
        constexpr size_t dock[]={120,121,130};
        std::vector<size_t> plan;
        size_t workspace=0,horizontal=0,bottom=0;
        if (requested.workspace) { plan.insert(plan.end(),{140,141});workspace=plan.size(); }
        if (requested.dock_horizontal) { plan.insert(plan.end(),{120,121});horizontal=plan.size(); }
        if (requested.dock_bottom) { plan.push_back(130);bottom=plan.size(); }
        assert(requested.matches(workspace,horizontal,bottom));
        assert(!requested.matches(workspace+1,horizontal,bottom));
        assert(!requested.matches(workspace,horizontal+1,bottom));
        assert(!requested.matches(workspace,horizontal,bottom+1));
        const auto prefix=plan.size();
        if (icons) plan.insert(plan.end(),{2,3,4,5,6,7,11,12,13,14});
        plan.insert(plan.end(),std::begin(folders),std::end(folders));
        for (size_t i=20;i<45;++i) plan.push_back(i);
        if (!horizontal) plan.insert(plan.end(),{120,121});
        if (!bottom) plan.push_back(130);
        for (int fail : {0,1,2,3}) {
            home_layout::EarlyInstallCost cost;
            size_t steps=0,controls=0;
            std::vector<size_t> seen,ready;
            auto ensure=[&](auto part){
                // A deterministic sample per validated install group. Never
                // attribute a fallback batch or a widget to its predecessor.
                if(auto* maps=home_layout::early_mapping_cost) {
                    assert(maps==(part.front()==140 ? &cost.workspace.maps :
                                  part.front()==120 ? &cost.dock.maps :
                                  part.front()==130 ? &cost.bottom.maps :
                                  part.front()==2 ? &cost.icons.maps :
                                  part.front()==90 ? &cost.folders.maps : nullptr));
                    maps->add({100,50},{140,60});
                }
                seen.insert(seen.end(),part.begin(),part.end());
                if (++steps==1 && (fail==1 || fail==2))return false;
                return !(fail==3 && part.front()==20);
            };
            const bool ok=home_layout::install_first_order(plan,workspace,horizontal,ensure,
                [&](auto part){assert(!home_layout::early_mapping_cost);controls+=part.size();},
                [&](auto){assert(!home_layout::early_mapping_cost);return fail==1;},bottom,false,
                [&](auto suffix){
                    assert(!fail || fail==3);
                    assert(controls==prefix && suffix.data()==plan.data()+prefix);
                    return home_layout::install_scale_order(suffix,icons,2,11,20,25,folders,dock,
                        ensure,[&]{ready.push_back(1);},[&]{ready.push_back(3);},
                        [&]{ready.push_back(2);},requested,{},&cost);
                },&cost);
            assert(ok==(fail==0));
            const bool reached_scales=!fail || fail==3;
            assert(!home_layout::early_mapping_cost);
            assert(cost.workspace.count==unsigned(workspace!=0));
            assert(cost.dock.count==unsigned(horizontal && (!workspace || fail!=2)));
            assert(cost.icons.count==unsigned(icons && reached_scales));
            assert(cost.folders.count==unsigned(reached_scales));
            assert(cost.bottom.count==unsigned(bottom && (fail!=2 || (!workspace && !horizontal))));
            for(auto* group:{&cost.workspace,&cost.dock,&cost.bottom,&cost.icons,&cost.folders}) {
                assert(group->maps.count==group->count);
                assert(group->maps.wall==40*group->count && group->maps.cpu==10*group->count);
            }
            if (!fail || fail==1)
                assert(std::is_permutation(seen.begin(),seen.end(),plan.begin(),plan.end()));
            if (fail==2) assert(steps==1);
            std::vector<size_t> expected;
            if (!fail || fail==3) {
                if (icons) expected.push_back(1);
                expected.push_back(2);
                if (!fail) expected.push_back(3);
            }
            assert(ready==expected);
        }
        // A missing builder, extra control or changed tail must not be
        // treated as a complete plan on a different launcher.
        const auto suffix=std::span<const size_t>(plan).subspan(prefix);
        auto no=[] { assert(false); };
        constexpr size_t titles[]={150,151};
        std::vector<size_t> labeled(suffix.begin(),suffix.end());
        labeled.insert(labeled.end(),std::begin(titles),std::end(titles));
        size_t published=0,visited=0;
        auto publish=[&]{++published;};
        assert(home_layout::install_scale_order(labeled,icons,2,11,20,25,folders,dock,
            [&](auto part){
                visited+=part.size();
                if (visited==labeled.size()) {
                    assert(part.size()==2 && part.front()==150 && part.back()==151);
                    assert(published==(icons ? 3u : 2u));
                }
                return true;
            },publish,publish,publish,requested,titles));
        assert(visited==labeled.size());
        auto unsplit=[&](auto input){
            home_layout::EarlyInstallCost cost;
            size_t calls=0;
            assert(home_layout::install_scale_order(input,icons,2,11,20,25,folders,dock,
                [&](auto part){++calls;return part.data()==input.data() && part.size()==input.size();},
                no,no,no,requested,titles,&cost));
            assert(calls==1);
            assert(!cost.icons.count && !cost.folders.count && !cost.bottom.count);
        };
        for (size_t i=0;i<labeled.size();++i) {
            auto mutated=labeled;
            mutated[i]=999;
            unsplit(mutated);
            mutated.erase(mutated.begin()+i);
            unsplit(mutated);
        }
        for (size_t i=0;i<suffix.size();++i) {
            std::vector<size_t> changed(suffix.begin(),suffix.end());
            changed[i]=999;
            size_t calls=0;
            assert(home_layout::install_scale_order(changed,icons,2,11,20,25,folders,dock,
                [&](auto part){++calls;return part.size()==changed.size();},no,no,no,requested));
            assert(calls==1);
        }
    }
    using home_layout::inset_only_first_render;
    home_layout::Config cfg{};
    assert(!inset_only_first_render(cfg));
    for (int delta : {0, 40}) {
        cfg.knobs[0].enabled=true;
        cfg.knobs[0].delta_dp=delta;
        assert(inset_only_first_render(cfg).dock_bottom);
        auto sequence=[](const home_layout::Config& c) {
            int order=0;
            home_layout::publish_during_discovery(c,[&]{order=order*10+1;},[&]{order=order*10+2;});
            return order;
        };
        assert(sequence(cfg)==21);
        for (auto flag : {&cfg.tweaks.recents_hide_clear, &cfg.tweaks.recents_no_clear,
                &cfg.tweaks.animation_open_enabled, &cfg.tweaks.animation_recents_enabled}) {
            *flag=true;
            assert(sequence(cfg)==12);
            *flag=false;
        }
        for (size_t i=1; i<cfg.knobs.size(); ++i) {
            auto other=cfg;
            other.knobs[i].enabled=true;
            const bool workspace=i>=2 && i<=4;
            assert(bool(inset_only_first_render(other))==workspace);
            assert(sequence(other)==(workspace ? 21 : 12));
        }
        for (auto& scale : cfg.object_scales) {
            scale.enabled=true;
            assert(!inset_only_first_render(cfg));
            scale.enabled=false;
        }
        for (auto flag : {&cfg.grid_enabled, &cfg.tweaks.hotseat_unlimited, &cfg.tweaks.icon_scale_enabled,
                &cfg.tweaks.folder_enabled, &cfg.tweaks.pad_enabled, &cfg.tweaks.fold_enabled,
                &cfg.drawer_hide_search, &cfg.dock_show_title, &cfg.folder_auto_close}) {
            *flag=true;
            assert(!inset_only_first_render(cfg));
            *flag=false;
        }
        cfg.dock_horizontal=8;
        assert(inset_only_first_render(cfg).dock_horizontal);
        assert(inset_only_first_render(cfg).dock_bottom);
        assert(sequence(cfg)==21);
        for (auto flag : {&cfg.folder.full_width, &cfg.folder.title_center, &cfg.folder.padding_enabled}) {
            *flag=1;
            assert(!inset_only_first_render(cfg));
            *flag=0;
        }
        cfg.dock_horizontal=0;
    }
    using State = home_layout::GuardStatus;
    for (bool worker : {false, true}) {
        for (auto initial : {State::blocked, State::installing, State::published}) {
            for (auto terminal : {State::blocked, State::installing, State::published}) {
                for (bool acquired : {false, true}) {
                    unsigned waits = 0, reads = 0;
                    const bool live = home_layout::await_existing_guard(worker, [&] {
                        return ++reads == 1 ? initial : terminal;
                    }, [&](auto budget) {
                        ++waits;
                        assert(budget == std::chrono::milliseconds(400));
                        return acquired;
                    });
                    const bool join = worker && initial != State::blocked;
                    assert(live == (join && acquired && terminal == State::published));
                    assert(waits == unsigned(join));
                    assert(reads == unsigned(worker) + unsigned(join && acquired));
                }
            }
        }
    }
    struct Record {
        int address, source, original, replacement, original_words;
        bool backend_owned, registered, patch_known;
        bool operator==(const Record&) const = default;
    };
    Record slot{};
    const Record target{1, 2, 3, 4, 5, false, false, false};
    using home_layout::prepare_layout_slot;
    assert(!prepare_layout_slot(slot, target, true) && slot == Record{});
    assert(!prepare_layout_slot(slot, Record{}, false));
    assert(prepare_layout_slot(slot, target, false) && slot == target);
    slot.backend_owned = slot.registered = slot.patch_known = true;
    const Record active = slot;
    assert(!prepare_layout_slot(slot, target, true) && slot == active);
    assert(prepare_layout_slot(slot, target, false) && slot == active);
    for (auto field : {&Record::address, &Record::source, &Record::original,
                       &Record::replacement, &Record::original_words}) {
        auto changed = target;
        ++(changed.*field);
        assert(!prepare_layout_slot(slot, changed, false) && slot == active);
    }
    for (auto flag : {&Record::backend_owned, &Record::registered, &Record::patch_known}) {
        Record stale{};
        stale.*flag = true;
        assert(!prepare_layout_slot(stale, target, false) && stale.*flag);
    }
    const std::array<size_t, 6> order{0, 1, 2, 3, 4, 5};
    for (int failure : {-1, 0, 2, 4}) {
        for (bool clean : {false, true}) {
            std::vector<int> calls;
            const auto live = home_layout::install_first_order(order, 4, 0,
                [&](auto part) {
                    assert(part.size() == 2 && part[1] == part[0] + 1);
                    calls.push_back(static_cast<int>(part[0]));
                    return calls.back() != failure;
                }, [&](auto) { calls.push_back(6); }, [&](auto pair) {
                    assert(pair[0] == 2 && pair[1] == 3);
                    calls.push_back(7);
                    return clean;
                });
            std::vector<int> expected{0};
            if (failure != 0) {
                expected.push_back(2);
                expected.push_back(failure == 2 ? 7 : 6);
                if (failure != 2 || clean) expected.push_back(4);
            }
            assert(calls == expected && live == (failure == -1));
        }
    }
    for (size_t end : {0, 1, 7}) {
        int count = 0;
        const auto live = home_layout::install_first_order(order, end, 0,
            [&](auto part) { ++count; return part.size() == order.size(); },
            [](auto) { assert(false); }, [](auto) { assert(false); return true; });
        assert(live == (end == 0) && count == (end == 0));
    }
    for (size_t end : {1, 2, 3, 4, 5, 6, 7}) {
        std::vector<size_t> calls;
        const bool live = home_layout::install_first_order(order, 2, end,
            [&](auto part) { calls.push_back(part.front()); return true; },
            [&](auto pair) { calls.push_back(pair.front()+10); },
            [](auto) { assert(false); return false; });
        assert(live == (end == 4));
        if (live) assert((calls == std::vector<size_t>{0,10,2,12,4}));
        else assert(calls.empty());
    }
    for (size_t workspace : {0, 2}) {
        std::vector<size_t> published;
        const bool live = home_layout::install_first_order(order, workspace, 4,
            [&](auto part) { return !workspace || part.front()!=0; },
            [&](auto pair) { published.push_back(pair.front()); },
            [](auto part) { return part.front()==0; });
        assert(live == !workspace);
        assert((published == std::vector<size_t>{2}));
    }
    for (size_t margin : {1,2,3,4,5,6,7}) {
        std::vector<size_t> calls;
        const bool live=home_layout::install_first_order(order,2,4,
            [&](auto group){ calls.push_back(group.front());return true; },
            [&](auto group){ calls.push_back(10+group.size()); },
            [](auto){ assert(false);return false; },margin);
        assert(live==(margin==5));
        if(live) assert((calls==std::vector<size_t>{0,12,2,12,4,11,5}));
        else assert(calls.empty());
    }
    for (size_t margin : {1,3,6}) {
        std::vector<size_t> published;
        assert(home_layout::install_first_order(order,0,0,
            [](auto){return true;},[&](auto group){published.push_back(group.front());},
            [](auto){assert(false);return false;},margin));
        assert((published==std::vector<size_t>{margin-1}));
    }
    // Grid persistence first, then bottom, workspace pair, horizontal pair
    // and optional tail. A pending failure must block every later group.
    const std::array<size_t,7> mixed{0,1,2,3,4,5,6};
    for (int failure : {-1,0,5,1,3,6}) for (bool clean : {false,true}) {
        std::vector<int> actual, expected;
        const bool live=home_layout::install_first_order(mixed,3,5,
            [&](auto part){
                const int id=static_cast<int>(part.front());
                assert(part.size()==((id==1||id==3)?2:1));
                actual.push_back(id);
                return id!=failure;
            },[&](auto part){actual.push_back(10+part.front());},
            [&](auto part){assert(int(part.front())==failure);return clean;},6,true);
        for (int id : {0,5,1,3,6}) {
            expected.push_back(id);
            if (id==failure && (!clean||!id)) break;
            if (id!=failure && id!=0 && id!=6) expected.push_back(10+id);
        }
        assert(actual==expected && live==(failure==-1));
    }
    for (size_t invalid : {1,2,3,4,5,7,8}) {
        assert(!home_layout::install_first_order(mixed,3,5,
            [](auto){assert(false);return false;},[](auto){assert(false);},
            [](auto){assert(false);return false;},invalid,true));
    }
    std::cout << "first_render_safety=ok\n";
}

static void check_workspace_mapping_retry() {
    for(int dock : {-8,0,8}) for(unsigned mask=0;mask<256;++mask) {
        home_layout::Config config;
        config.dock_horizontal=dock;
        for(unsigned i=0;i<config.knobs.size();++i)config.knobs[i].enabled=mask&(1u<<i);
        const auto requested=home_layout::requested_insets(config);
        const auto plan=home_layout::inset_only_first_render(config);
        const bool insets=(mask&0x1d) || dock!=0;
        assert(bool(requested)==insets);
        assert(bool(plan)==(insets && !(mask&~0x1du)));
        if(plan) {
            assert(plan.workspace==bool(mask&0x1c));
            assert(plan.dock_horizontal==(dock!=0));
            assert(plan.dock_bottom==bool(mask&1));
        }
        for(unsigned available:{0u,1u,2u,4u,5u}) {
            unsigned attempts=0;
            home_layout::retry_first_mapping(bool(requested),
                [&]{return attempts<available;},[&]{++attempts;});
            // Once the image exists its contract is final, even if the
            // first-render binder refused a malformed or unknown image.
            assert(attempts==(insets?std::min(4u,available):0u));
        }
    }
    std::cout<<"workspace_mapping_retry_cases=3840\n";
}

template<class Word>
static void check_guards(const std::vector<unsigned char>& image) {
    using P = plan_of<Word>;
    assert(image.size() >= sizeof(P::identity));
    assert(!std::memcmp(image.data(), P::identity, sizeof(P::identity)));
    for (const auto& g : P::guards) {
        assert(size_t(g.va) + g.size <= image.size());
        assert(size_t(g.offset) + g.size <= sizeof(P::guard_bytes));
        assert(!std::memcmp(image.data() + g.va, P::guard_bytes + g.offset, g.size));
    }
    std::cout << "startup_guard_regions=" << std::size(P::guards) << '\n';
}

int main(int argc, char **argv) {
    check_icon_percent();
    check_workspace_mapping_retry();
    check_first_render_safety();
    image_identity::Identity identity;
    assert(select_variant(identity) == PlanVariant::Unknown);
    identity.label = "device";
    identity.resolved = true;
    assert(select_variant(identity) == PlanVariant::Unknown);
    for (const auto& item : image_identity::kKnown) {
        std::memcpy(identity.sha, item.sha, sizeof(identity.sha));
        auto expected = std::strcmp(item.label, "device") == 0 ? PlanVariant::Device
            : std::strcmp(item.label, "s44") == 0 ? PlanVariant::S44
            : std::strcmp(item.label, "402") == 0 ? PlanVariant::V402 : PlanVariant::V405;
        assert(select_variant(identity) == expected);
        identity.sha[0] = 'z';
        assert(select_variant(identity) == PlanVariant::Unknown);
    }
    static_assert(((FolderSpacing | Workspace | FolderGeometry) & ~kUnsupported) == FolderSpacing);
    static_assert(declined_error(Workspace | FolderGeometry) == Error::UnsupportedConfiguration);
    static_assert(declined_error(PhoneGridRust) == Error::EarlierRustDeadline);
    static_assert(declined_error(IconScale) == Error::LateConfiguration);
    static_assert(declined_error(0) == Error::None);
    if (argc != 3 || std::strlen(argv[2]) != 64) return 2;
    std::memcpy(identity.sha, argv[2], sizeof(identity.sha));
    std::ifstream stream(argv[1],std::ios::binary | std::ios::ate);
    if (!stream || stream.tellg() <= 0 || stream.tellg() > 128 * 1024 * 1024) return 2;
    std::vector<unsigned char> bytes(static_cast<size_t>(stream.tellg()));
    stream.seekg(0);
    if (!stream.read(reinterpret_cast<char*>(bytes.data()),bytes.size())) return 2;
    switch (select_variant(identity)) {
        case PlanVariant::Device: check_guards<plan::Word>(bytes); break;
        case PlanVariant::S44: check_guards<plan_s44::Word>(bytes); break;
        case PlanVariant::V402: check_guards<plan_402::Word>(bytes); break;
        case PlanVariant::V405: check_guards<plan_405::Word>(bytes); break;
        case PlanVariant::Unknown: std::cout << "startup_guard_regions=unrecognised\n"; break;
    }
}
