/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_grid_feature_resolver.h"

// Emulate the scalar inputs at the five original windows. No APK code is run.
static void check_folder_replay(const home_layout::FolderGeometryContract& contract,
                                const home_layout::GridFieldOffsets& field) {
    using namespace home_layout;
    std::array<uint64_t,512> objects{},stack{};
    std::array<uint64_t,4096> thread{},table{};
    std::array<uint64_t,88> regs{};
    const auto grid=reinterpret_cast<uintptr_t>(objects.data())+1;
    const auto origin=grid+1024,margin=grid+2048;
    const auto fp=reinterpret_cast<uintptr_t>(stack.data()+stack.size());
    const auto saved=reinterpret_cast<uintptr_t>(regs.data());
    const auto thr=reinterpret_cast<uintptr_t>(thread.data());
    const auto tbl=reinterpret_cast<uintptr_t>(table.data());
    const auto d=[&](unsigned n){return workspace_read<double>(saved,160+n*16);};
    assert(grid>>32==origin>>32);
    workspace_write(grid,field.columns,int64_t{4});
    workspace_write(grid,field.cell_width,100.);
    workspace_write(grid,field.cell_height,120.);
    workspace_write(grid,field.origin,uint32_t(origin));
    workspace_write(origin,7,10.);
    workspace_write(margin,7,10.);
    if(contract.padding_getter) {
        assert(contract.table&&contract.singleton&&contract.table<sizeof(thread)&&contract.singleton<sizeof(table));
        workspace_write(thr,contract.table,tbl);
        workspace_write(tbl,contract.singleton,uintptr_t{0x1235});
    }
    // A pending settings change, a cloned grid, and an off/on cycle must
    // all use the last *painted* snapshot for both position and preview.
    WorkspaceRenderSnapshot snapshot;
    enum Case {Stock,Inset,OneRow,Invalid,Painted,Reset,WrongWidth,CarryFull};
    for(auto c:{Stock,Inset,OneRow,Invalid,Painted,Reset,WrongWidth,CarryFull}){
        if(c>=WrongWidth&&!contract.padding_getter)continue;
        if(c!=Reset)snapshot=WorkspaceRenderSnapshot{};
        if(c==Painted)snapshot.rendered(grid+128,4,6,100,120,8,12,96,115);
        if(c==Reset)snapshot.rendered(grid,4,6,100,120,0,0,100,120);
        if(c==CarryFull){
            for(unsigned i=1;i<=8;++i)assert(snapshot.hold_folder(fp-i*64,true,5,15));
            assert(!snapshot.hold_folder(fp,false,20,10));
            assert(!snapshot.take_folder(fp-64,false).frame);
        }
        const bool adjust=c==Inset||c==Painted;
        const bool zero=c==Stock||c==Painted;
        const double top=zero?0:12,bottom=zero?0:18,side=c==Invalid?81:zero?0:8;
        const double width=c==WrongWidth?101:adjust?96:100;
        const double height=adjust?115:120;
        const double x=10+(adjust?8:0)+width;
        workspace_write(grid,field.rows,int64_t(c==OneRow?1:6));
        const auto before=objects;
        const auto run=[&](unsigned kind){
            return folder_geometry_body(fp,grid>>32,saved,kind,top,bottom,side,&snapshot,&field,&contract,thr);
        };
        for(bool preview:{false,true}){
            const auto& frame=contract.frame[preview];
            const unsigned w=preview?2:3;
            stack.fill(0xabcdef);
            regs.fill(0x123456);
            workspace_write(fp,frame[0],uintptr_t{1});
            if(!preview)workspace_write(fp,frame[2],uintptr_t{11});
            workspace_write(fp,frame[w],c==WrongWidth?101.:100.);
            workspace_write(fp,frame[w+1],contract.padding_getter?-999.:120.);
            regs[0]=grid;
            assert(run(preview?2:0)==(adjust||c==Stock||c==Reset));
            assert(workspace_read<double>(fp,frame[w])==width);
            assert(workspace_read<double>(fp,frame[w+1])==height);
            assert(!regs[21]);
            if(contract.padding_getter) {
                assert(regs[0]==0x1235&&regs[1]==0x123456&&d(0)==120.);
                // The next original find overwrites the outgoing word, then
                // the padding getter returns the untouched origin double.
                if(!preview)workspace_write(fp,frame[5],uintptr_t{0x98765});
                workspace_write(saved,160,10.);
            } else {
                assert(d(0)==(adjust?18.:10.));
                if(preview)assert(regs[1]==1);
                else assert(regs[0]==1&&regs[1]==origin);
            }
            if(preview) {
                workspace_write(fp,frame[4],d(0)+width);
                regs[3]=3;
            } else {
                workspace_write(saved,176,1.);
                workspace_write(saved,192,width);
                assert(run(4)&&d(0)==x&&d(1)==x&&d(3)==width&&regs[1]==11);
                assert(!regs[21]&&!regs[23]&&!regs[27]);
                regs[0]=3;
            }
            regs[1]=margin;
            assert(run(preview?3:1));
            if(preview)assert(workspace_read<double>(fp,frame[4])==x);
            assert(d(0)==(adjust?22.:10.)&&d(1)==height&&d(2)==3*height);
            assert(!regs[21]&&!regs[23]&&!regs[25]&&regs[5]==0x123456);
            assert(!snapshot.take_folder(fp,preview).frame&&objects==before);
        }
        if(c==CarryFull)for(unsigned i=1;i<=8;++i)assert(snapshot.take_folder(fp-i*64,true).side==5);
    }
}

static bool check_folder_geometry(const home_layout::features::GridGeometryFeature& geometry,
                                  const std::vector<std::byte>& image) {
    using namespace home_layout;
    using home_dynamic::Body;
    uint32_t va[8]{};
    std::array<Body,8> bodies;
    const auto read=[&](uint32_t addr,size_t size,Body& out){
        if(addr>image.size()||size>(image.size()-addr)/4)return false;
        out.resize(size);
        std::memcpy(out.data(),image.data()+addr,size*4);
        return true;
    };
    for(size_t i=0;i<bodies.size();++i){
        size_t span,offset;
        assert(std::cin>>va[i]>>span>>offset);
        assert(span&&span<=0x4000&&!(span&3)&&va[i]==offset&&read(va[i],span/4,bodies[i]));
    }
    FolderGeometryContract contract;
    if(!features::folder_geometry_from_roots(va,bodies,geometry,contract,read))return false;
    assert(contract.padding_getter==geometry.landing.padding_getter);
    std::cout<<"folder_geometry_sites";
    for(unsigned i=0;i<5;++i) {
        const unsigned owner=i==2||i==3;
        std::cout<<" "<<std::hex<<va[owner]+contract.site[i]<<std::dec;
        auto& b=bodies[owner];
        for(size_t j=contract.site[i]/4;j<contract.site[i]/4+4;++j){
            FolderGeometryContract rejected;
            b.at(j)^=1;
            assert(!features::folder_geometry_from_roots(va,bodies,geometry,rejected,read));
            b.at(j)^=1;
        }
    }
    FolderGeometryContract rejected;
    const auto reject=[&]{assert(!features::folder_geometry_from_roots(va,bodies,geometry,rejected,read));};
    for(unsigned owner:{0u,1u}){
        auto& b=bodies[owner];
        const auto original=b;
        b.pop_back();reject();b=original;
        b.insert(b.begin()+contract.site[owner*2]/4+1,0xd503201fu);reject();b=original;
        auto branch=std::find_if(b.begin(),b.end(),[](uint32_t word){
            return (word&0xff000010u)==0x54000000u;
        });
        assert(branch!=b.end());
        const auto target=contract.site[owner*2]/4+1;
        *branch=(*branch&~0xffffe0u)|(uint32_t(target-(branch-b.begin()))<<5);
        reject();b=original;
    }
    for(unsigned root:{3u,4u,5u,6u}){va[root]+=4;reject();va[root]-=4;}
    for(size_t count:{19u,28u}){
        assert(!features::folder_geometry_from_roots(va,bodies,geometry,rejected,
            [&](uint32_t addr,size_t n,Body& out){
                if(!read(addr,n,out))return false;
                if(n==count)out.back()^=1;
                return true;
            }));
    }
    if(contract.padding_getter){
        auto bad=geometry;
        bad.landing.padding_target+=4;
        assert(!features::folder_geometry_from_roots(va,bodies,bad,rejected,read));
        bad.landing={};
        assert(!features::folder_geometry_from_roots(va,bodies,bad,rejected,read));
        for(unsigned i:{3u,4u,12u,13u,18u,19u,21u}){bodies[2][i]^=0x400;reject();bodies[2][i]^=0x400;}
    }
    check_folder_replay(contract,geometry.fields);
    std::cout<<" scalar_replays=5 negative_controls=passed\n";
    return true;
}
