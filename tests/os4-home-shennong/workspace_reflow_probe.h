/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_drop_geometry.h"
#include <array>
#include <cassert>

static void check_workspace_reflow() {
    using namespace home_layout;
    // Synthetic locals let the same test exercise both versions of the
    // padding getter independently of the launcher image being inspected.
    std::array<uint64_t,128> objects{},stack{},registers{};
    const auto grid=reinterpret_cast<uintptr_t>(objects.data())+1;
    const auto delegate=grid+128,info=grid+256,origin=grid+384;
    const auto fp=reinterpret_cast<uintptr_t>(stack.data()+stack.size());
    const auto saved=reinterpret_cast<uintptr_t>(registers.data());
    const auto heap=grid>>32;
    assert(heap==origin>>32);
    GridFieldOffsets fields{7,15,23,7,15,31,39,7};
    home_dynamic::GeometryFrame layout{-8,-16,-24,-32,-40,-48,-56,-64,-72,-80,-88};
    DropGeometryContract drop{};
    drop.receiver=-96;
    drop.column=-104;
    drop.row=-112;
    drop.width=-120;
    drop.height=-128;
    workspace_write(grid,fields.origin,uint32_t(origin));
    workspace_write(delegate,fields.occupied_grid,uint32_t(grid));
    workspace_write(fp,layout.info,info);
    workspace_write(grid,fields.cell_width,100.);
    WorkspaceRenderSnapshot snapshot;
    const auto configure=[&](int64_t columns,int64_t rows,double height) {
        workspace_write(grid,fields.columns,columns);
        workspace_write(grid,fields.rows,rows);
        workspace_write(grid,fields.cell_height,height);
        workspace_write(info,fields.item_col,columns-1);
        workspace_write(info,fields.item_row,rows-1);
        workspace_write(fp,layout.width,100.);
        workspace_write(fp,layout.height,height);
        workspace_write(fp,drop.column,columns-1);
        workspace_write(fp,drop.row,rows-1);
        workspace_write(fp,drop.width,100.);
        workspace_write(fp,drop.height,height);
    };
    const auto begin_drop=[&] {
        workspace_write(saved,0,grid);
        workspace_write(saved,8,origin);
        workspace_write(saved,160,0.);
        return drop_geometry_body(fp,heap,saved,0,&fields,12,18,8,&snapshot,&drop);
    };
    const auto finish_drop=[&] {
        workspace_write(saved,8,origin);
        workspace_write(saved,160,double(workspace_read<int64_t>(fp,drop.row)));
        workspace_write(saved,176,workspace_read<double>(fp,drop.height));
        drop_geometry_body(fp,heap,saved,1,&fields,0,0,0,&snapshot,&drop);
        return workspace_read<double>(saved,176);
    };
    const auto check_layout=[&](int columns,int rows,double raw,double resting) {
        configure(columns,rows,raw);
        const double width=100.-16./columns,height=resting-30./rows;
        const double x=8+(columns-1)*width,y=12+(rows-1)*height;
        for (bool occupied:{false,true}) {
            workspace_write(fp,layout.grid,occupied?delegate:grid);
            assert(inset_workspace_frame(fp,heap,occupied,&fields,12,18,8,nullptr,&snapshot,&layout));
            assert(workspace_read<double>(fp,layout.out_x)==(occupied?x:8));
            assert(workspace_read<double>(fp,layout.out_y)==(occupied?y:12));
            assert(workspace_read<double>(fp,layout.out_width)==width);
            assert(workspace_read<double>(fp,layout.out_height)==height);
            // A pending change to zero must not replace the painted geometry.
            double g[4]{};
            assert(folder_grid_geometry(grid,0,0,0,g,&snapshot,&fields));
            assert(g[0]==8 && g[1]==12 && g[2]==width && g[3]==height);
        }
        assert(begin_drop());
        assert(workspace_read<double>(saved,160)+(columns-1)*workspace_read<double>(fp,drop.width)==x);
        assert(finish_drop()==y);
    };

    for (bool getter:{false,true}) {
        snapshot=WorkspaceRenderSnapshot{};
        drop.padding_getter=getter;
        check_layout(4,6,120,120);
        check_layout(4,6,90,120); // temporary height-only shrink while editing
        check_layout(4,6,120,120);
        check_layout(4,8,90,90);  // same width, new row count
        check_layout(8,8,65,65);  // same width, new column count
        check_layout(4,6,120,120);
        configure(4,1,90);
        workspace_write(fp,layout.grid,grid);
        assert(!inset_workspace_frame(fp,heap,false,&fields,12,18,8,nullptr,&snapshot,&layout));
        check_layout(4,6,120,120);

        // Abandon an X computation before Y. Reuse the same frame for an
        // invalid target, then a valid one. No old top offset may leak through.
        configure(4,6,120);
        assert(begin_drop());
        configure(4,1,120);
        assert(!begin_drop());
        assert(finish_drop()==0.);
        configure(4,6,120);
        assert(begin_drop());
        configure(4,6,120);
        workspace_write(fp,drop.width,101.);
        assert(!begin_drop());
        assert(finish_drop()==600.);
        check_layout(4,6,120,120);
    }
}
