/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_feature_code.h"
#include "home_first_render_cost.h"
#include "home_layout_inventory.h"
#include "nativehook/memory_read.h"
#include <cassert>
#include <sstream>
#include <tuple>
#if defined(__linux__)
#include <sys/mman.h>
#include <unistd.h>
#endif

static void check_first_render_cost() {
    using namespace home_layout::first_render;
    Cost totals;
    totals.add({20,10},{120,23});
    totals.add({121,24},{144,35});
    assert(totals.count==2 && totals.wall==123 && totals.peak==100 && totals.cpu==24);
    // A clock failure must not turn into a large unsigned duration. Keep
    // counting calls and sampling the other clock independently.
    totals.add({145,-1},{160,36});
    totals.add({160,36},{160,36});
    assert(totals.count==4 && totals.cpu==-1 && totals.wall==138 && totals.peak==100);
    Cost reversed;
    reversed.add({10,2},{9,3});
    reversed.add({11,3},{14,4});
    assert(reversed.wall==-1 && reversed.peak==-1 && reversed.cpu==2);
    { Measure idle(nullptr); }
    { Measure measure(&reversed); }
    assert(reversed.count==3);
}

static void check_read_regions() {
    const std::string a=" 1000-2000\tr-xp 0000a000 08:02 17 /space between words\n";
    const std::string b="2000-3000 rw-s 0000b000 08:02 17 /second (deleted)\n";
    const std::string tail="3000-5000 ---p 0 00:00 0\n";
    const std::vector<nhk::ReadRegion> expected{
        {0x1000,0x2000,0xa000,17,8,2,"r-xp"}, {0x2000,0x3000,0xb000,17,8,2,"rw-s"}};
    std::vector<nhk::ReadRegion> out;
    assert(nhk::ParseReadableRanges(a+b+tail,0x1ff8,16,out) && out==expected);
    const auto reject=[&](const std::string& text,uintptr_t address=0x1ff8,size_t size=16) {
        assert(!nhk::ParseReadableRanges(text,address,size,out));
        assert(out==expected); // Never expose a partial or invalid range.
    };
    reject(a+b+tail,0x2fff,2);
    reject(a+b+tail,0x1ff8,0);
    reject(a+b+tail,UINTPTR_MAX-1,4);
    reject(a+tail);
    reject(a+b.substr(0,b.size()-1));
    reject(a+b+"\n");
    reject(a+b+std::string(1,'\0')+tail);
    reject(a+b+a);
    for (const auto* suffix : {"3000-4000 r--p 0 00:00\n", "3000-4000 r--p 0 00:00 0q\n",
                               "3000-4000 r--p 0 100000000:0 0\n", "3000-4000 rwxp! 0 0:0 0\n",
                               "3000-4000 r--p 0g 0:0 0\n", "3000-3000 r--p 0 0:0 0\n"}) {
        reject(a+b+suffix);
    }
    reject("1000-2000 r-xp ffffffffffffffff 08:02 17\n"+b);
    assert(nhk::ParseReadableRanges(a+b+tail,0x1000,4096,out));
    assert(out.size()==1 && out.front()==expected.front());
}

static void check_boundary_budgets() {
    using home_layout::features::Code;
    constexpr size_t offset=0x1000;
    std::vector<std::byte> image(offset+2000000*4);
    const auto put=[&](size_t at,uint32_t v){
        for(unsigned n=0;n<4;++n)image[at+n]=std::byte(v>>(8*n));
    };
    put(0,0x464c457f); put(4,0x0102); put(16,(183u<<16)|3); // ELF64 LE, AArch64 DYN
    put(32,64); put(54,56|(1u<<16));
    const auto segment=[&](size_t at,uint32_t file,uint32_t va,uint32_t words){
        put(at,1); put(at+4,5); put(at+8,file); put(at+16,va);
        put(at+32,4*words); put(at+40,4*words);
    };
    segment(64,offset,0x1000,1999999);
    // Repeated calls to one target must still consume the raw evidence budget.
    for(uint32_t i=0;i<2000000;++i)put(offset+4*i,0x94000000u|((-i)&0x03ffffffu));
    const auto limit=Code::parse(image);
    assert(limit && limit->functions().size()==1);
    segment(64,offset,0x1000,2000000);
    assert(!Code::parse(image));
    segment(64,offset,0x1000,400001);
    for(uint32_t i=0;i<400001;++i)put(offset+4*i,0x94000000u); // BL to self
    assert(!Code::parse(image));
    put(54,56|(2u<<16));
    segment(64,offset,0x2000,1);
    segment(120,offset+4,0x1000,65);
    put(offset,0x94000000u|((-960u)&0x03ffffffu)); // 0x2000 -> 0x1100
    for(uint32_t i=1;i<=65;++i)put(offset+4*i,0xd503201fu);
    const auto cross=Code::parse(image);
    assert(cross&&cross->functions().size()==3);
    assert(cross->functions()[0].va==0x1000&&cross->functions()[1].va==0x1100
        &&cross->functions()[2].va==0x2000);
    segment(64,offset,0x1100,1); // overlapping executable ranges
    assert(!Code::parse(image));
}

// Reference the previous sort/unique implementation on the complete images.
// Compare all bodies as well as boundaries, not just the selected features.
static void check_executable_inventory(const std::vector<std::byte>& image,
    const home_layout::features::Code& code) {
    const auto segments=nhk::elf::parse_program_segments(image);
    assert(segments);
    std::vector<nhk::elf::ProgramSegment> ranges;
    for(const auto& p:*segments)
        if(p.type==nhk::elf::kProgramTypeLoad && (p.flags&1))ranges.push_back(p);
    std::sort(ranges.begin(),ranges.end(),[](auto a,auto b){return a.vaddr<b.vaddr;});
    std::vector<uint32_t> entries;
    for(const auto& r:ranges) {
        entries.push_back(r.vaddr);
        for(size_t i=0;i<r.filesz;i+=4) {
            const uint32_t va=r.vaddr+i;
            const auto* p=image.data()+r.offset+i;
            const auto w=nhk::load_le32(p);
            if(i+4<r.filesz&&w==0xa9bf79fdu&&nhk::load_le32(p+4)==0xaa0f03fdu)
                entries.push_back(va);
            uint32_t callee=0;
            if(home_dynamic::target(w,va,callee)&&std::any_of(ranges.begin(),ranges.end(),
                [&](auto s){return callee>=s.vaddr&&uint64_t(callee)+4<=s.vaddr+s.filesz;}))
                entries.push_back(callee);
        }
    }
    std::sort(entries.begin(),entries.end());
    entries.erase(std::unique(entries.begin(),entries.end()),entries.end());
    assert(entries.size()==code.functions().size());
    size_t i=0;
    for(const auto& r:ranges) {
        const auto end=r.vaddr+r.filesz;
        while(i<entries.size() && entries[i]<end) {
            const auto& f=code.functions()[i];
            assert(f.va==entries[i] && f.va>=r.vaddr);
            const auto next=i+1<entries.size()?std::min<uint64_t>(end,entries[i+1]):end;
            assert(f.words.size()*4==next-f.va);
            assert(!std::memcmp(f.words.data(),image.data()+r.offset+(f.va-r.vaddr),next-f.va));
            ++i;
        }
    }
    assert(i==entries.size());
}

static void check_layout_inventory() {
    const std::string apk="/data/app/dir with blanks/base.apk", lib="/system/lib64/libapp.so";
    const std::string row="1000-2000 r-xp 00002000 08:01 532 "+apk+" (deleted)\n";
    constexpr size_t block=home_layout::kLayoutInventoryBlockBytes;
    // The caller inventory must be exactly the APK subset of the full
    // parser, before matching a source or choosing an executable window.
    const auto compare_apks=[](const std::string& text,size_t count) {
        std::istringstream full(text),fast(text);
        auto all=nhk::parse_file_mappings(full);
        std::erase_if(all,[](const auto& m){return !nhk::strip_deleted(m.path).ends_with(".apk");});
        const auto selected=home_layout::launcher_apk_inventory(fast);
        assert(selected.size()==count&&selected.size()==all.size());
        const auto fields=[](const auto& m){
            return std::tie(m.begin,m.end,m.file_offset,m.device_major,m.device_minor,
                m.inode,m.executable,m.writable,m.path);
        };
        for(size_t i=0;i<count;++i)assert(fields(selected[i])==fields(all[i]));
    };
    const std::string sibling="2000-3000 rw-s 00003000 0a:02 533 /other/split.apk";
    const std::string alt="3000-4000 r-xp 00000000 08:01 534 "+apk+"\n";
    compare_apks(row+sibling+".bak\n"+alt+row+sibling,4);
    // An ignored, malformed or shorter line cannot reuse the tail of a
    // previously selected row. Check literal fields independently of the
    // full stream parser, which shares the same single-row decoder.
    const std::string last="9000-a000 rw-s 00003000 0a:02 533 /z.apk";
    for (size_t split=0;split<=last.size();++split) {
        const auto prefix=row+"malformed.apk\n";
        const auto pad=std::string(block-prefix.size()-1-split,'x')+"\n";
        std::istringstream in(prefix+pad+last);
        const auto rows=home_layout::launcher_apk_inventory(in);
        assert(rows.size()==2 && rows[0].path==apk+" (deleted)" && rows[0].executable);
        const auto& m=rows[1];
        assert(m.begin==0x9000 && m.end==0xa000 && m.file_offset==0x3000);
        assert(m.device_major==10 && m.device_minor==2 && m.inode==533);
        assert(!m.executable && m.writable && m.path=="/z.apk");
    }
    compare_apks(row+sibling+" (deleted) (deleted)\n"+sibling+"/x.so\n",1);
    compare_apks(row+std::string(nhk::kMaxFileInventoryLines,'\n'),0);
    compare_apks(row+std::string(nhk::kMaxFileInventoryBytes-row.size(),'x'),0);
    const auto compare=[&](const std::string& text, size_t expected){
        std::istringstream full(text),fast(text);
        const auto old=nhk::parse_file_mappings(full);
        const auto now=home_layout::layout_inventory(fast,apk,lib);
        const std::vector<nhk::ImageContainer> owners{{apk,0x2000,0x6000},{lib,0,0x5000}};
        const auto a=nhk::owned_image_mappings(old,owners), b=nhk::owned_image_mappings(now,owners);
        assert(a.size()==expected&&a.size()==b.size());
        for(size_t i=0;i<a.size();++i) {
            assert(a[i].begin==b[i].begin&&a[i].end==b[i].end);
            assert(a[i].file_offset==b[i].file_offset&&a[i].container_offset==b[i].container_offset);
            assert(a[i].source_at(a[i].begin,4)==b[i].source_at(b[i].begin,4));
        }
    };
    compare("",0);
    compare(row,1);
    // Shift the block boundary through every character, including the slash,
    // deletion marker, and newline. Also test an exact-block EOF in both forms.
    for(size_t split=0;split<=row.size();++split) {
        auto text=std::string(block-split-1,'x')+"\n"+row;
        compare_apks(text+alt+sibling,3);
        compare(text,1);
        text.pop_back();
        compare(text,1);
    }
    compare(std::string(2*block+17,' ')+row,1);
    compare(row+std::string(block-row.size()-1,'x')+"\n"+row,0);
    const auto prefix=row+std::string(block-row.size()-row.size()+6,'x')+"\n";
    compare(prefix+"2000-3000 rwxp 00003000 08:01 532 "+apk+" (deleted)\n",0);
    compare(prefix+"2000-3000 rwxp 00003000 08:01 532 "+apk+" (deleted).bak\n",1);
    compare(prefix+"2000-3000 rwxp 00003000 08:01 532 "+apk+" (deleted) (deleted)\n",1);
    compare(prefix+"2000-3000 r-xp 00003000 08:01 534 "+apk+"\n"+row,0);
    compare(row+row,0); // ambiguous executable overlap
    compare(row+"2000-3000 rwxp 00003000 08:01 532 "+apk,0);
    compare(row+"2000-3000 r-xp 00003000 08:01 0 "+apk,0);
    compare(row+"2000-3000 r-xp 00003000 08:01 532 "+apk,1); // coalesced
    compare(row+"2000-3000 r-xp 00003000 08:01 534 "+apk,2);
    compare(row+"2000-3000 r-xp 00003000 08:01 534 /prefix"+apk,1);
    compare(row+"2000-3000 rwxp 00000000 00:00 0 [anon:jit-cache]\n",1);
    compare(row+"2000-3000 rwxp 00006000 08:01 532 "+apk,1); // sibling image in APK
    compare(row+"malformed\n3000-4000 r-xp 00001000 08:02 24 "+lib,2);
    compare(row+std::string(nhk::kMaxFileInventoryLines-1,'\n'),1);
    compare(row+std::string(nhk::kMaxFileInventoryLines,'\n'),0);
    compare(row+std::string(nhk::kMaxFileInventoryLines-1,'\n')+"x",0);
    compare(row+std::string(nhk::kMaxFileInventoryBytes-row.size()-1,'x'),1);
    compare(row+std::string(nhk::kMaxFileInventoryBytes-row.size(),'x'),0);
    compare(row+std::string(nhk::kMaxFileInventoryBytes-row.size()-1,'x')+"\n",1);
    compare(row+std::string(nhk::kMaxFileInventoryBytes-row.size(),'x')+"\n",0);
    // A failure after a complete valid block must not publish its prefix.
    struct FailingBuffer final : std::stringbuf {
        using std::stringbuf::stringbuf;
        bool first=true;
        std::streamsize xsgetn(char* out,std::streamsize n) override {
            if(!first)throw std::ios_base::failure("read interrupted");
            first=false;
            return std::stringbuf::xsgetn(out,n);
        }
    } broken(row+std::string(block-row.size()-1,'x')+"\n");
    std::istream interrupted(&broken);
    assert(home_layout::layout_inventory(interrupted,apk,lib).empty());
    assert(interrupted.bad());
    broken.first=true;
    interrupted.clear();
    interrupted.seekg(0);
    assert(home_layout::launcher_apk_inventory(interrupted).empty()&&interrupted.bad());
    std::istringstream bad(row);
    bad.setstate(std::ios::badbit);
    assert(home_layout::layout_inventory(bad,apk,lib).empty());
    std::istringstream failed(row);
    failed.setstate(std::ios::failbit);
    assert(home_layout::layout_inventory(failed,apk,lib).empty());
    std::istringstream same(row),only_dart(row);
    assert(home_layout::layout_inventory(same,apk,apk).size()==1);
    assert(home_layout::layout_inventory(only_dart,{},apk).size()==1);
    home_layout::InventoryCost timing;
    std::istringstream split(std::string(block-1,'x')+"\n"+row);
    const auto measured=home_layout::layout_inventory(split,apk,lib,&timing);
    assert(measured.size()==1 && measured.front().path==apk+" (deleted)");
    assert(timing.inventory.count==1 && timing.stream.count==2 && !timing.ownership.count);
    std::istringstream invalid(row);
    invalid.setstate(std::ios::badbit);
    assert(home_layout::layout_inventory(invalid,apk,lib,&timing).empty());
    assert(timing.inventory.count==2 && timing.stream.count==3);
#if defined(__linux__)
    // Read a real, anonymous file through the production filebuf. Force the
    // same allocation-failure branch with a null buffer. The selected row
    // straddles the larger refill size and has no terminating newline.
    const int fd=::memfd_create("layout-inventory-test",MFD_CLOEXEC);
    assert(fd>=0);
    const auto path="/proc/self/fd/"+std::to_string(fd);
    const std::string input=std::string(32*1024-9,'x')+"\n"+row.substr(0,row.size()-1);
    const auto written=::write(fd,input.data(),input.size());
    assert(written==static_cast<ssize_t>(input.size()));
    const auto read_file=[&](bool fallback) {
        return fallback ? home_layout::read_layout_inventory_file(path.c_str(),apk,lib,nullptr,nullptr)
                        : home_layout::read_layout_inventory_file(path.c_str(),apk,lib);
    };
    for(bool fallback:{false,true}){
        const auto rows=read_file(fallback);
        assert(rows.size()==1&&rows[0].path==apk+" (deleted)"&&rows[0].file_offset==0x2000);
    }
    // A new snapshot must see the updated file, including over-budget input.
    const std::string extra(nhk::kMaxFileInventoryLines,'\n');
    const auto appended=::write(fd,extra.data(),extra.size());
    assert(appended==static_cast<ssize_t>(extra.size()));
    assert(read_file(false).empty()&&read_file(true).empty());
    const int closed=::close(fd);
    assert(closed==0);
#endif
}
