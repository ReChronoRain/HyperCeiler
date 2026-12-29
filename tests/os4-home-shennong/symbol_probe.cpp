/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Real SymbolIndex, XZ decoder, executable-range scanner and cache validation.
// Only the Android file view and cache storage are replaced with test buffers.
#include "tweaks/symtab.h"
#include "tweaks/htcache.h"
#include "nativehook/elf_image.h"
#include <cassert>
#include <cstring>
#include <fstream>
#include <iostream>

namespace home_layout_engine {
static std::vector<uint8_t> cache;
uint64_t ImageIdentity(const Image&) {return 1;}
bool LoadSymbolCache(uint64_t,std::vector<uint8_t>* out) {
    *out=cache;
    return !cache.empty();
}
bool SaveSymbolCache(uint64_t,const std::vector<uint8_t>& bytes) {
    cache=bytes;
    return true;
}
bool ReadImageFile(const Image& image,uint64_t off,void* out,size_t size) {
    if(off>image.fileViewBytes||size>image.fileViewBytes-off)return false;
    std::memcpy(out,reinterpret_cast<void*>(image.base+off),size);
    return true;
}
}

int main(int argc,char** argv) {
    using namespace home_layout_engine;
    assert(argc>2);
    std::ifstream input(argv[1],std::ios::binary|std::ios::ate);
    assert(input&&input.tellg()>0&&input.tellg()<=128*1024*1024);
    std::vector<std::byte> bytes(static_cast<size_t>(input.tellg()));
    input.seekg(0);
    assert(input.read(reinterpret_cast<char*>(bytes.data()),bytes.size()));
    const auto segments=nhk::elf::parse_program_segments(bytes);
    assert(segments);
    Image image{};
    image.base=reinterpret_cast<uintptr_t>(bytes.data());
    image.fileViewBytes=bytes.size();
    for(const auto& s:*segments)if(s.type==nhk::elf::kProgramTypeLoad&&(s.flags&nhk::elf::kFlagExecute)){
        assert(image.segmentCount<std::size(image.segments)&&s.offset==s.vaddr);
        assert(s.offset<bytes.size()&&s.filesz<=bytes.size()-s.offset);
        image.segments[image.segmentCount++]={image.base+s.vaddr,image.base+s.vaddr+s.filesz,s.flags};
    }
    auto& index=SymbolIndex::Instance();
    if(!index.EnsureLoaded(image)) {
        std::cerr<<index.status()<<'\n';
        return 1;
    }
    for(int i=2;i<argc;++i) {
        uint32_t va=0,size=0,span=0;
        if(!index.Find(argv[i],&va,&size)||!index.SpanFrom(va,&span)) {
            std::cerr<<"Unregistered or rejected runtime root "<<argv[i]<<'\n';
            return 1;
        }
        std::cout<<va<<" "<<span<<" "<<va<<'\n';
    }
    uint32_t leaf=0,size=0;
    constexpr auto name="FolderIconGetxController.isInHotseat";
    assert(index.Find(name,&leaf,&size)&&size==108);
    index.ResetForTest();
    assert(index.TryLoadCached(image)&&index.Has(name));
    // A stale valid index may not admit a malformed leaf. Alter only our copy.
    for(unsigned word:{0u,4u,6u,14u,20u,21u,22u,24u,25u,26u}) {
        const auto at=leaf+word*4+(word==26?3:0);
        bytes.at(at)^=std::byte{1};
        index.ResetForTest();
        assert(!index.TryLoadCached(image)&&!index.Has(name));
        bytes.at(at)^=std::byte{1};
    }
    index.ResetForTest();
    assert(index.TryLoadCached(image)&&index.Has(name));
}
