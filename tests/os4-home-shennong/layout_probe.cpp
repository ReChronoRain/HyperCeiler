/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Read-only host test. The ARM64 code is data only. No launcher code is executed.
#include <algorithm>
#include <fstream>
#include <iostream>
#include <initializer_list>
#include <cassert>
#include <map>
#include <string>
#include "home_icon_feature_resolver.h"
#include "home_folder_feature_resolver.h"
#include "home_medium_folder_scale.h"
#include "home_folder_closed_size.h"
#include "home_folder_title_center.h"
#include "home_folder_preview_return.h"
#include "home_animation_feature_resolver.h"
#include "home_widget_feature_resolver.h"
#include "home_title_feature_resolver.h"
#include "home_desktop_title_feature.h"
#include "home_custom_title_feature.h"
#include "home_grid_feature_resolver.h"
#include "home_dock_position_feature.h"
#include "home_columns_feature_resolver.h"
#include "home_indicator_feature_resolver.h"
#include "home_widget_move_feature_resolver.h"
#include "home_drawer_feature_resolver.h"
#include "home_recents_haptic_resolver.h"
#include "home_hotseat_capacity_feature.h"
#include "big_folder_probe.h"
#include "folder_geometry_probe.h"
#include "first_render_probe.h"
#include "workspace_reflow_probe.h"

using namespace home_layout::features;

static bool check(const char* name, bool match) {
    std::cout << name << '=' << (match ? "matched" : "unresolved") << '\n';
    return match;
}

static void check_folder_close_roles(const Code& code,const IconFeature& icon,
                                     const FolderCloseFeature& expected) {
    home_dynamic::Body config;
    assert(code.body(icon.current,config));
    std::array<Function,2> pair{};
    pair[0].va=expected.init;
    pair[1].va=expected.cache;
    for(auto& f:pair)assert(code.body(f.va,f.words));
    const auto original=pair;
    const auto resolve=[&](std::span<const Function> input){
        return folder_detail::close_roles(input,icon,config);
    };
    // Both source orders must give the same owners and all five sites.
    for(unsigned i=0;i<2;++i) {
        const auto result=resolve(pair);
        assert(result&&result->init==expected.init&&result->cache==expected.cache);
        assert(result->sites==expected.sites&&result->cache_sites==expected.cache_sites);
        assert(!resolve(std::span(pair).first(1)));
        assert(!resolve(std::array{pair[0],pair[0],pair[1]}));
        assert(!resolve(std::array{pair[0],pair[1],pair[0]}));
        std::swap(pair[0],pair[1]);
    }
    assert(!resolve({}));
    for(size_t role=0;role<2;++role) {
        assert(pair[role].words==original[role].words);
        const auto sites=role ? std::span<const uint32_t>(expected.cache_sites)
                              : std::span<const uint32_t>(expected.sites);
        for(uint32_t offset:sites) {
            auto broken=pair;
            const auto index=offset/4;
            auto& words=broken[role].words;
            assert(offset%4==0&&index<words.size());
            words[index]^=1;
            assert(!resolve(broken));
            words.resize(index);
            assert(!resolve(broken));
        }
        auto short_body=pair;
        for(size_t n : {0u,7u}) {
            short_body[role].words.assign(original[role].words.begin(),original[role].words.begin()+n);
            assert(!resolve(short_body));
        }
    }
    for(bool grid : {false,true}) {
        auto wrong=icon;
        (grid ? wrong.render.grid : wrong.render.value)^=8;
        assert(!folder_detail::close_roles(pair,wrong,config));
    }
    std::cout<<"folder close independent roles and ambiguity guards passed\n";
}

static void check_center_guards() {
    using home_layout::folder_center_pool;
    uint32_t pool = 0;
    home_dynamic::Body a{0x7100043f,0x54000061,0xf96f5b60,0x14000001,
        0x6b16001f,0x54000041,0xf96f6360,0xaa1d03ef};
    home_dynamic::Body b{0x7100045f,0x54000061,0xf96f5b61,0x14000001,
        0x6b16003f,0x54000061,0xf96f6360,0x14000002,0xaa0103e0,0xaa1d03ef};
    assert(folder_center_pool(a,pool) && pool == 0x5eb0);
    assert(folder_center_pool(b,pool) && pool == 0x5eb0);
    auto both = a;
    both.insert(both.end(),b.begin(),b.end());
    assert(folder_center_pool(both,pool) && pool == 0x5eb0);
    both[a.size()+2] ^= 0x400;
    assert(!folder_center_pool(both,pool));
    both = b;
    both.insert(both.end(),b.begin(),b.end());
    assert(!folder_center_pool(both,pool));
    for (auto i : {0,2,4,8}) {
        auto broken = b;
        broken[i] ^= (i == 8 ? 0x10000 : 1);
        assert(!folder_center_pool(broken,pool));
    }
}

static void check_title_guards(const Code& code,const DockTitleFeature& feature) {
    for (const auto& builder : feature.builders) {
        home_dynamic::Body b;
        assert(code.body(builder.va,b));
        const auto& gate = builder.plan.gates[1];
        const size_t at = gate.offset/4;
        assert(gate.replacement == (builder.plan.drag_overlay ? 0xd503201fu : 0x14000005u));
        b[at] ^= 0x20;
        assert(!home_layout::resolve_dock_title(b,builder.va,feature.scope));
        b[at] ^= 0x20;
        if (!builder.plan.drag_overlay) continue;
        for (auto j : {at+1,at+3}) {
            b[j] ^= 0x20;
            assert(!home_layout::resolve_dock_title(b,builder.va,feature.scope));
            b[j] ^= 0x20;
        }
    }
}

static void check_label_replay(const Code& code,const CustomTitleFeature& f) {
    const auto& s=f.sites[0];
    home_dynamic::Body body;
    assert(code.body(s.owner,body));
    if (s.label_in_x5) {
        const auto start=s.patch/4;
        assert(s.resume == s.patch+20);
        for (auto i : {start+1,start+2,start+3,start+4}) {
            auto broken=body;
            broken[i]^=1;
            assert(!title_x5_window(code,s.owner,broken,start,s.source_frame));
        }
        auto broken=body;
        broken[start-1]=0x14000002u;
        assert(!title_x5_window(code,s.owner,broken,start,s.source_frame));
    }
    const unsigned reg=s.label_in_x5?4:2;
    for (const bool renamed : {false,true}) {
        uint64_t x[32]{};
        std::array<uint64_t,512> frame{};
        std::array<unsigned char,65544> controller{};
        for(unsigned i=0;i<32;++i)x[i]=i+100;
        x[29]=reinterpret_cast<uintptr_t>(frame.data()+frame.size());
        x[28]=2;
        const uint32_t model=0x1111,label=0x2221;
        std::memcpy(controller.data()+s.model_field,&model,4);
        std::memcpy(controller.data()+s.label_field,&label,4);
        auto local=[&](int off)->uint64_t& {
            assert(off<0 && off>=-4096 && off%8==0);
            return frame.at(int(frame.size())+off/8);
        };
        local(s.source_frame)=reinterpret_cast<uintptr_t>(controller.data());
        if (s.aux_frame)local(s.aux_frame)=0x3333;
        unsigned calls=0;
        replay_shortcut_label(s,x,[&](uint64_t old,uint64_t app){
            assert(old==0x200002221ull && app==0x200001111ull);
            ++calls;
            return renamed?0x200004441ull:old;
        });
        assert(calls==1 && x[reg]==local(s.source_frame));
        assert(x[reg+1]==local(s.label_frame));
        assert(local(s.label_frame)==(renamed?0x200004441ull:0x200002221ull));
        if (s.aux_frame)assert(x[reg+2]==0x3333);
        for(unsigned i=0;i<28;++i)
            if(i!=reg&&i!=reg+1&&(!s.aux_frame||i!=reg+2))assert(x[i]==i+100);
    }
}

static void check_drop_replay(const Code& code,const GridGeometryFeature& geometry,
    std::vector<std::byte>& image) {
    using namespace home_layout;
    const auto& f=geometry.landing;
    const auto& fields=geometry.fields;
    assert(code.supports_padding_getter()==f.padding_getter);
    if(f.padding_getter) {
        Function owner;owner.va=geometry.drop;
        assert(code.body(owner.va,owner.words));
        const auto site=f.site[0]/4;
        uint32_t padding=0;int32_t origin=0;
        assert(grid_padding_getter(code,owner,geometry.current,padding,origin));
        assert(origin==fields.origin);
        for(auto i:{site-1,site,site+1,site+2,site+3,site+4,site+5}) {
            auto broken=owner;
            broken.words[i]^=1;
            assert(!grid_padding_getter(code,broken,geometry.current,padding,origin));
        }
        const auto segments=nhk::elf::parse_program_segments(image);
        assert(segments);
        for(const auto& p:*segments)if(p.type==4) {
            image[p.offset+16]^=std::byte{1};
            const auto other=Code::parse(image);
            image[p.offset+16]^=std::byte{1};
            assert(other&&!other->supports_padding_getter());
            assert(!grid_geometry_feature(*other));
        }
    }
    for(bool valid : {true,false}) {
        std::array<unsigned char,8192> data{};
        std::array<uint64_t,512> stack{};
        std::array<uint64_t,88> regs{};
        const auto saved=reinterpret_cast<uintptr_t>(regs.data());
        const auto fp=reinterpret_cast<uintptr_t>(stack.data()+stack.size());
        const auto grid=reinterpret_cast<uintptr_t>(data.data())+1;
        const auto origin=grid+4096;
        const auto heap=origin>>32;
        workspace_write(grid,fields.columns,int64_t{4});
        workspace_write(grid,fields.rows,int64_t{6});
        workspace_write(grid,fields.origin,uint32_t(origin));
        workspace_write(grid,fields.cell_width,100.);
        workspace_write(grid,fields.cell_height,120.);
        workspace_write(origin,7,10.);
        workspace_write(fp,f.column,int64_t{2});
        workspace_write(fp,f.row,int64_t{3});
        workspace_write(fp,f.width,100.);
        workspace_write(fp,f.height,valid?120.:110.);
        workspace_write(fp,f.receiver,uint64_t{0x12345});
        workspace_write(saved,0,grid);
        workspace_write(saved,8,origin);
        workspace_write(saved,160,10.);
        WorkspaceRenderSnapshot snapshot;
        assert(drop_geometry_body(fp,heap,saved,0,&fields,12,18,8,&snapshot,&f)==valid);
        assert(regs[0]==2&&regs[1]==origin);
        assert(workspace_read<double>(saved,160)==(valid?18.:10.));
        assert(workspace_read<double>(fp,f.width)==(valid?96.:100.));
        assert(workspace_read<double>(fp,f.height)==(valid?115.:110.));
        if (f.padding_getter) {
            assert(workspace_read<double>(saved,176)==2.);
            assert(workspace_read<double>(saved,192)==(valid?96.:100.));
            assert(workspace_read<double>(saved,208)==(valid?192.:200.));
        }
        workspace_write(saved,160,3.);
        workspace_write(saved,176,workspace_read<double>(fp,f.height));
        assert(drop_geometry_body(fp,heap,saved,1,&fields,12,18,8,&snapshot,&f)==valid);
        assert(workspace_read<double>(saved,176)==(valid?367.:340.));
        assert(regs[1]==0x12345);
    }
}

static void check_capacity(const Code& code,const CapacityFeature& bank,std::vector<std::byte>& image) {
    using namespace home_layout;
    struct Symbol {uint32_t va,span;size_t offset;};
    auto symbol=[&](){
        Symbol s{};
        assert(std::cin>>s.va>>s.span>>s.offset);
        assert(s.offset<image.size()&&s.span<=image.size()-s.offset);
        return s;
    };
    const auto drag=symbol(),fixed=symbol(),maximum=symbol();
    const auto& site=bank.sites[3];
    assert(site.owner==drag.va && site.word.offset+4<=drag.span);
    assert(capacity_drag_source(code,site,fixed.va,maximum.va));
    bool has_animation=false;
    assert(std::cin>>has_animation);
    Symbol animation{},duration{};
    if(has_animation) {
        animation=symbol();duration=symbol();
        home_dynamic::Body unrelated;
        CapacityResolved false_positive;
        assert(code.body(animation.va,unrelated));
        assert(capacity_site(unrelated,animation.va,3,maximum.va,duration.va,false_positive));
        assert(!capacity_drag_source(code,{animation.va,false_positive},duration.va,maximum.va));
        for(const auto& candidate:bank.sites)assert(candidate.owner!=animation.va);
    }
    // Keep both four-word comparisons intact. A damaged phone-mode call or
    // saved count reload must reject the whole bank without falling through
    // to the animation's comparison. Changes exist only in the input buffer.
    assert(fixed.span>=24*4 && site.word.offset>=7*4);
    for(size_t offset:{fixed.offset+23*4,drag.offset+site.word.offset-7*4}) {
        image[offset]^=std::byte{1};
        const auto broken=Code::parse(image);
        image[offset]^=std::byte{1};
        assert(broken&&!capacity_feature(*broken));
    }
    // A changed build-id alone must not affect the structural proof.
    // Remove the real comparison as well and leave the false match intact.
    const auto segments=nhk::elf::parse_program_segments(image);
    assert(segments);
    bool changed=false;
    for(const auto& p:*segments)if(p.type==4&&p.filesz>=17) {
        assert(p.offset+16<image.size());
        image[p.offset+16]^=std::byte{1};
        {
            const auto unknown=Code::parse(image);
            assert(unknown);
            const auto same=capacity_feature(*unknown);
            assert(same&&same->sites[3].owner==drag.va);
        }
        image[drag.offset+site.word.offset]^=std::byte{1};
        const auto broken=Code::parse(image);
        image[drag.offset+site.word.offset]^=std::byte{1};
        image[p.offset+16]^=std::byte{1};
        assert(broken&&!capacity_feature(*broken));
        home_dynamic::Body owner;
        CapacityResolved word;
        assert(broken->body(drag.va,owner));
        assert(!capacity_site(owner,drag.va,3,maximum.va,fixed.va,word));
        if(has_animation) {
            assert(broken->body(animation.va,owner));
            assert(capacity_site(owner,animation.va,3,maximum.va,duration.va,word));
        }
        changed=true;
    }
    assert(changed);
    std::cout<<"capacity_drag_owner=HotseatDragHandler._isSeatsFull unknown_build_controls=passed\n";
}

// Inspect the actual delegate independently of the two position return sites.
// The newer layout calls calculatePositionX directly, boxes D0 at +7,
// writes that box into the closure and later reloads it into Offset.dx.
// The seven-word box-constraint constructor and five-word Offset constructor
// are both present. Applying the same margin again would shift icons twice.
static void check_dock_position(const GridGeometryFeature& geometry,const DockPositionFeature& feature,
                                const std::vector<std::byte>& image) {
    using namespace home_layout;
    using namespace home_dynamic;
    uint32_t va;
    size_t span,offset;
    assert(std::cin>>va>>span>>offset);
    assert(span&&span<=0x4000&&!(span&3)&&offset<=image.size()&&span<=image.size()-offset);
    Body b(span/4);
    std::memcpy(b.data(),image.data()+offset,span);
    unsigned direct=0;
    for(size_t i=0;i<b.size();++i)if(dart_call_to(b[i],va+uint32_t(i*4),feature.owner)) {
        ++direct;
        assert(i>=4&&i+113<b.size());
        assert(ldx(b[i-4],2,3)&&imm9(b[i-4])==geometry.fields.item_col&&ldx(b[i-2],29,2));
        assert(b[i+10]==0xfc007000u&&ldx(b[i+11],29,2)&&mem(b[i+12],0xb8000000u,2,0));
        assert(b[i+103]==b[i+11]&&ldw(b[i+104],2,0)&&imm9(b[i+104])==imm9(b[i+12])
            &&b[i+105]==0x8b1c8000u&&b[i+106]==0xfc407000u&&std_(b[i+107],29,0)
            &&dart_is_bl(b[i+108])&&ldd(b[i+109],29,0)&&imm9(b[i+109])==imm9(b[i+107])
            &&stx(b[i+110],29,0)&&b[i+111]==0xfc007000u&&ldd(b[i+112],29,0)
            &&b[i+113]==0xfc00f000u);
    }
    if(geometry.landing.padding_getter)assert(direct==1&&!geometry.hotseat);
    else assert(!direct&&geometry.hotseat==va);
    for(unsigned arm:{0u,1u})for(int i:{-1,0,1,2,3,4})for(int delta:{-21,-20,0,8,80,81}) {
        std::array<uint64_t,512> stack{};
        std::array<double,8> saved{};
        saved.fill(100.);
        const auto frame=reinterpret_cast<uintptr_t>(stack.data()+stack.size());
        workspace_write(frame,feature.count,int64_t{4});
        workspace_write(frame,feature.index,int64_t(i));
        const bool valid=i>=0&&i<4&&delta!=0&&delta>=-20&&delta<=80;
        assert(inset_dock_position(frame,saved.data(),arm,delta,feature)==valid);
        for(size_t j=0;j<saved.size();++j)
            assert(saved[j]==100.+(valid&&j==(arm?4u:6u)?delta*(3.-2.*i)/4.:0.));
    }
    std::cout<<"dock_cell_layout="<<(direct?"direct_position":"legacy_delegate")
             <<" position_arms=2 replay_cases=72\n";
}

static void check_desktop_title(const Code& code) {
    namespace dt=home_layout::features::desktop_title;
    using namespace home_dynamic;
    uint32_t label=0,factory=0,height=0;
    assert(std::cin>>label>>factory>>height);
    Function builder{label,{}}, config{factory,{}};
    assert(label && factory && code.body(label,builder.words) && code.body(factory,config.words));
    assert(dt::config_factory(config.words));
    uint32_t offset=0;
    constexpr uint32_t original[]={0xb846f001,0x8b1c8021,0xfc427020,0xfc1a03a0};
    const auto result=dt::resolve(code);
    if(unique(builder.words,original,std::size(original),offset)) {
        assert(!result);
        std::cout<<"desktop_title_path=inline-height\n";
        return;
    }
    assert(result && height && result->owner==label && result->getter==height && result->config==factory);
    const size_t font=(result->font-label)/4,style=(result->height-label)/4;
    assert(font>0 && style>font+8 && style+4<=builder.words.size());
    // No stale values from another frame, producer, config or style initializer.
    auto reject=[&](size_t at,uint32_t change) {
        Function copy=builder;
        copy.words.at(at)^=change;
        assert(!dt::match(code,copy,config));
    };
    reject(font-1,1);       // unrelated controller
    reject(font+1,0x8000);  // widget frame
    reject(font+5,0x4000);  // drawer flag
    reject(style-6,1);      // wrong getter
    reject(style-5,0x8000); // no matching line count multiplier
    reject(style,0x4000);
    reject(style+1,0x8000);
    reject(style+2,0x4000);
    reject(style+3,0x8000);
    Body getter;
    assert(code.body(height,getter));
    uint32_t controller=0;
    assert(target(builder.words[font-1],result->font-4,controller));
    assert(dt::height_getter(getter,height,controller));
    getter[getter.size()-4]^=1;
    assert(!dt::height_getter(getter,height,controller));
    config.words[8]^=0x4000;
    assert(!dt::config_factory(config.words));
    std::cout<<"desktop_title_path=returned-height negative_controls=11\n";
}

// The base recents graph can be present when optional animation or haptic
// groups are absent. Only report complete groups with one site per role.
static void check_recent_groups(const recent::Plan& plan) {
    using Action = recent::Action;
    using Config = home_layout::RecentConfig;
    auto check_group = [&](const char* name, bool resolved, int setting,
                           std::initializer_list<Action> actions) {
        for (const auto action : actions) {
            const auto count = std::count_if(plan.sites.begin(), plan.sites.end(),
                [&](const auto& site) {
                    if (site.action != action) return false;
                    assert(site.setting == setting);
                    return true;
                });
            assert(count == (resolved ? 1 : 0));
        }
        const auto count = std::count_if(plan.sites.begin(), plan.sites.end(),
            [&](const auto& site) { return site.setting == setting; });
        assert(size_t(count) == (resolved ? actions.size() : 0));
        std::cout << "recents_group." << name << '=' << (resolved ? "present" : "absent") << '\n';
    };
    check_group("dismiss", plan.dismiss.has_value(), Config::DismissAnimation,
                {Action::DismissPlain, Action::DismissStack, Action::DismissScale, Action::DismissOpacity});
    check_group("close-haptic", plan.close_haptic.has_value(), Config::CloseHaptic,
                {Action::CloseHaptic, Action::CloseStockHaptic});
}

int main(int argc, char** argv) {
    check_center_guards();
    check_workspace_reflow();
    if (argc != 2) return 2;
    std::ifstream input(argv[1], std::ios::binary | std::ios::ate);
    if (!input || input.tellg() <= 0 || input.tellg() > 128 * 1024 * 1024) return 2;
    std::vector<std::byte> image(static_cast<size_t>(input.tellg()));
    input.seekg(0);
    if (!input.read(reinterpret_cast<char*>(image.data()), image.size())) return 2;
    const auto parsed = Code::parse(image);
    if (!parsed) return 2;
    const Code& code = *parsed;
    check_executable_inventory(image,code);
    check_boundary_budgets();
    check_first_render_cost();
    check_layout_inventory();
    check_read_regions();
    std::cout << "first-render inventory equivalence and rejection guards passed\n";
    std::cout << "functions=" << code.functions().size() << '\n';
    const auto icon = icon_feature(code);
    const auto geometry = grid_geometry_feature(code);
    check("icon", bool(icon));
    check("workspace_geometry", bool(geometry));
    if(geometry)check_drop_replay(code,*geometry,image);
    check("grid_autofit", bool(grid_autofit_feature(code)));
    const auto capacity=capacity_feature(code);
    check("dock_capacity", bool(capacity));
    check("drawer", bool(drawer::resolve(code)));
    check("indicator_margin", bool(indicator_margin_feature(code)));
    check("indicator_policy", bool(indicator_policy_feature(code)));
    check("indicator_slide", bool(indicator_slide_feature(code)));
    check("animation_ratio", bool(animation_ratio_feature(code)));
    check("animation_magic", bool(animation_magic_feature(code)));
    check("widget_scale", bool(widget_scale_feature(code)));
    check("widget_move", bool(widget_move_feature(code)));
    const auto dockTitle = dock_title_feature(code);
    check("dock_title", bool(dockTitle));
    if (dockTitle) check_title_guards(code,*dockTitle);
    const auto custom=icon&&dockTitle?custom_title_feature(code,*icon,*dockTitle):std::nullopt;
    check("custom_title",bool(custom));
    if(custom)check_label_replay(code,*custom);
    const char* failure = nullptr;
    const auto recent_plan = recent::resolve(code, &failure);
    if (check("recents", bool(recent_plan))) check_recent_groups(*recent_plan);
    if (failure) std::cout << "recents_reason=" << failure << '\n';
    check("recents_haptic", bool(home_layout::haptic::resolve(code)));
    if (icon) {
        const auto desktop = desktop_icon_feature(code, *icon);
        check("desktop", bool(desktop));
        check("progress", desktop && progress_icon_feature(code, *icon, *desktop));
        const auto close=folder_close_feature(code,*icon);
        if(check("folder_close",bool(close)))check_folder_close_roles(code,*icon,*close);
        check("folder_return", bool(folder_return_feature(code, *icon)));
        check("drawer_font", bool(drawer_font_feature(code, *icon)));
        FolderFeatures folders;
        check("folder", resolve_folders(code, icon->current, folders));
        check("medium_folder", bool(medium_folder_feature(code, icon->current)));
        check("folder_closed_size", bool(folder_closed_size(code)));
    }
    const auto grid = geometry ? geometry->current : icon ? icon->current : 0;
    if (grid && (!icon || grid == icon->current)) {
        check("columns", bool(columns_feature(code, grid)));
        const auto margin=layout_scalar_feature(code, grid, true);
        check("dock_margin", margin && margin->total_margin_caller
            && std::count(margin->margin_callers.begin(),margin->margin_callers.end(),
                margin->total_margin_caller)==1);
        check("dock_position", bool(dock_position_feature(code, grid)));
        check("folder_row", bool(layout_scalar_feature(code, grid, false)));
    }
    // Same nine named roots and symbol spans as bind_folder_title_center().
    uint32_t va[9]{}, span[9]{};
    std::array<home_dynamic::Body, 7> roots;
    for (unsigned i = 0; i < 9; ++i) {
        size_t offset;
        if (!(std::cin >> va[i] >> span[i] >> offset) || span[i] == 0 || span[i] > 0x4000
            || (span[i] & 3) || offset > image.size() || span[i] > image.size() - offset) return 2;
        if (i < roots.size()) {
            roots[i].resize(span[i] / 4);
            std::memcpy(roots[i].data(), image.data() + offset, span[i]);
        }
    }
    if(capacity)check_capacity(code,*capacity,image);
    check("big_folder_size",geometry&&check_big_folder(geometry->fields,image));
    check("folder_geometry",geometry&&check_folder_geometry(*geometry,image));
    if(geometry) {
        const auto position=dock_position_feature(code,grid);
        assert(position);
        check_dock_position(*geometry,*position,image);
    }
    uint32_t a = 0, b = 0;
    check_desktop_title(code);
    check("folder_center_agreement", home_layout::folder_center_pool(roots[1], a)
        && home_layout::folder_text_alignment_center_pool(roots[0], b) && a == b);
    return check("folder_title", bool(folder_title_center(code, va[7], va[7] + span[7],
        va[6], va[8], roots))) ? 0 : 1;
}
