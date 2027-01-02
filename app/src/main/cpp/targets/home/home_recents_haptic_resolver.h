/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_feature_code.h"
#include "home_dynamic_layout.h"
#include "home_recents_haptic_tracker_shapes.h"
#include <optional>

namespace home_layout::haptic {
struct Plan {
    uint32_t site_mask=0x7f; // Only a complete, independently proven notification/layout family is enabled.
    bool shared_list=false; // One notification owner now serves both list and stack layouts.
    std::array<uint32_t,7> sites{}; // Four scoped notifications, grid/list/stack extent sources.
    uint32_t begin=0,end=0,start_cid=0,update_cid=0,end_cid=0,double_cid=0;
    uint32_t item=0,single=0,padding=0,inverse=0,start_producer=0,start_factory=0;
    int32_t depth=0,metrics=0,pixels=0,payload=0,axis=0,spacing=0,stack_extent=0,drag_details=0;
    uint32_t horizontal_pool=0;
};
namespace shapes {
// ARM64 Dart code-generator/register and local branch contracts. Every image
// address, pool/static displacement, field, stack slot and class ID is decoded.
// A matched instruction shape alone is insufficient: resolve proves the linked
// notification, metrics, layout calculator and inverse-index relationships.
inline uint32_t mask(uint32_t w) {
    if((w&0xfc000000u)==0x94000000u)return 0xfc000000u;
    if((w&0x3b200c00u)==0x38000000u)return 0xffe00fffu;
    if((w&0x3b000000u)==0x39000000u)return 0xffc003ffu;
    if((w&0xffc003e0u)==0x91400360u||(w&0xffc003e0u)==0x91400340u)return 0xffc003ffu;
    if((w&0xffc003ffu)==0xd10001efu||(w&0xffc003ffu)==0xd100001eu)return 0xffc003ffu;
    if((w&0xff800000u)==0xd2800000u||(w&0xff800000u)==0xf2800000u
        ||(w&0xff800000u)==0x92800000u)return 0xffe0001fu;
    return 0xffffffffu;
}
inline bool matches(const home_dynamic::Body& b,std::span<const uint32_t> shape) {
    if(b.size()!=shape.size())return false;
    for(size_t i=0;i<shape.size();++i)if((b[i]&mask(b[i]))!=shape[i])return false;
    for(auto w:b)if((w&0x3b200c00u)==0x38000000u){
        const auto off=home_dynamic::imm9(w);const auto base=home_dynamic::rn(w);
        if(base==29){if(!home_dynamic::frame_slot(b,off))return false;}
        else if(base!=15&&off!=-1&&!home_dynamic::field(off))return false;
    }
    return true;
}
inline constexpr uint32_t start_producer[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xaa0103e2u,0xf80003a1u,0xb8400043u,0x8b1c8063u,0xf80003a3u,
    0x6b16007fu,0x54000980u,0xf8400040u,0xd34c7c00u,0xaa0203e1u,0xd100001eu,0xf87e7abeu,0xd63f03c0u,
    0xaa0003e2u,0xf84003a0u,0xf80003a2u,0xb8400001u,0x8b1c8021u,0xb8400020u,0x8b1c8000u,0xaa0003e1u,
    0x94000000u,0xaa0003e1u,0xf84003a0u,0xf80003a1u,0xf8400002u,0xd34c7c42u,0x92800011u,0x8b110050u,
    0xf100061fu,0x540000a9u,0x92800011u,0x8b110050u,0xf100061fu,0x54000188u,0xf84003a0u,0x94000000u,
    0xf84003a3u,0xb8000003u,0xf84003a4u,0xb8000004u,0xf800001fu,0xaa0003e1u,0xaa0403e2u,0x94000000u,
    0x14000021u,0xf84003a3u,0xaa0103e4u,0xb8400001u,0x8b1c8021u,0x6b16003fu,0x54000400u,0xb8400025u,
    0x8b1c80a5u,0xaa0503e0u,0xf80003a5u,0xaa1603e2u,0xaa1603e1u,0xd2800004u,0x36000060u,0xf8400004u,
    0xd34c7c84u,0xd2800011u,0xeb11009fu,0x54000080u,0xf9400368u,0xf9400363u,0x94000000u,0x94000000u,
    0xaa0003e1u,0xf84003a0u,0xb8000020u,0xf84003a0u,0xb8000020u,0xf84003a2u,0xb8000022u,0xf800003fu,
    0x94000000u,0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x94000000u,0x94000000u,
};
inline constexpr uint32_t begin[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xb8400080u,0xb8400082u,0x8b1c8042u,0x91400370u,0xf9400210u,
    0x6b10005fu,0x540000e1u,0xb8400082u,0x8b1c8042u,0x4b020003u,0x8b23cba0u,0xf9400000u,0x14000002u,
    0x910082c0u,0xf80003a0u,0xb8400022u,0x8b1c8042u,0x372000a2u,0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,
    0xd65f03c0u,0x910082c3u,0xb8000023u,0xb8000020u,0xb8400022u,0x8b1c8042u,0xaa0203e1u,0xf9400362u,
    0x94000000u,0xf84003a0u,0x37200100u,0x910082c1u,0xd2800002u,0xf9400364u,0x94000000u,0xd2800001u,
    0xf9400364u,0x94000000u,0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,
};
inline constexpr uint32_t end[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xaa0103e0u,0xf80003a1u,0xb8400001u,0x8b1c8021u,0x362000a1u,
    0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x9100c2c2u,0xb8000002u,0xb8400001u,0x8b1c8021u,
    0x94000000u,0xf84003a0u,0xb8400001u,0x8b1c8021u,0x37200121u,0x9100c2c1u,0xb8000001u,0xd2800002u,
    0xf9400364u,0x94000000u,0xd2800001u,0xf9400364u,0x94000000u,0xaa1603e0u,0xaa1d03efu,0xa8c179fdu,
    0xd65f03c0u,
};
inline constexpr uint32_t phone[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xf80003a1u,0xf80003a2u,0xf8400040u,0xb40000a0u,0x9100c2c0u,
    0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000061u,
    0xf9400362u,0x94000000u,0x91400370u,0xf9400210u,0xf90001f0u,0xf9400364u,0x94000000u,0xaa0003e1u,
    0xf84003a0u,0xf80003a1u,0xf8400002u,0xd34c7c42u,0xf80003a2u,0xd2800011u,0xeb11005fu,0x54000181u,
    0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000081u,0x91400362u,0xf9400042u,0x94000000u,
    0xaa0003e1u,0xf9400364u,0x94000000u,0xf84003a0u,0xd2800011u,0xeb11001fu,0x54000161u,0xf9400340u,
    0xf9400000u,0xf9400370u,0x6b10001fu,0x54000081u,0x91400362u,0xf9400042u,0x94000000u,0xaa0003e1u,
    0x94000000u,0xf84003a0u,0xd2800011u,0xeb11001fu,0x54000ec1u,0xf84003a0u,0xf84003a2u,0xb8400001u,
    0x8b1c8021u,0xb8400020u,0x8b1c8000u,0xf80003a0u,0x6b16001fu,0x54000e20u,0xaa0203e1u,0x94000000u,
    0xf84003a0u,0xd2800011u,0xb8716801u,0x8b1c8021u,0xf84003a2u,0xfc400041u,0xfc0003a1u,0xfc400022u,
    0x1e623823u,0xa9460743u,0x91004063u,0xeb03003fu,0x54000c69u,0xf9000343u,0xd1003c63u,0xd2800001u,
    0xf2a00001u,0xf8000061u,0xfc000060u,0xa9460b41u,0x91004021u,0xeb01005fu,0x54000c49u,0xf9000341u,
    0xd1003c21u,0xd2800002u,0xf2a00002u,0xf8000022u,0xfc000023u,0xf9400362u,0x94000000u,0xf80003a0u,
    0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000061u,0xf9400362u,0x94000000u,0xb8400001u,
    0x8b1c8021u,0x94000000u,0x372000e0u,0xf84003a0u,0xd2800011u,0xb8716801u,0x8b1c8021u,0xf84003a2u,
    0x94000000u,0xf84003a0u,0xb8400001u,0x8b1c8021u,0x6b16003fu,0x540001a0u,0xb8400022u,0x8b1c8042u,
    0xaa0203e1u,0x94000000u,0x6b16001fu,0x540000e0u,0xf84003a0u,0xd2800011u,0xb8716801u,0x8b1c8021u,
    0xf84003a2u,0x94000000u,0xf84003a0u,0xfc4003a0u,0xb8400001u,0x8b1c8021u,0xf9400370u,0x6b10003fu,
    0x540006e0u,0xfc400021u,0x1e614022u,0x1e602040u,0x5400024du,0xb8400001u,0x8b1c8021u,0x372001a1u,
    0xb8400001u,0x8b1c8021u,0x36200101u,0xf84003a1u,0x9100c2c2u,0x94000000u,0x94000000u,0xf84003a0u,
    0x910082c2u,0xb8000002u,0x9100c2c0u,0x14000010u,0x910082c2u,0x14000002u,0x910082c2u,0xb8400001u,
    0x8b1c8021u,0x372000e1u,0xf84003a1u,0x94000000u,0xf84003a1u,0x9100c2c0u,0xb8000020u,0x14000004u,
    0x9100c2c0u,0x14000002u,0x9100c2c0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x94000000u,0xadbf0de1u,
    0x3c9f0de0u,0xf81f8de0u,0x94000000u,0xaa0003e3u,0xf84085e0u,0x3cc105e0u,0xacc10de1u,0x17ffff9bu,
    0xadbf0de1u,0xa9bf0de0u,0x94000000u,0xaa0003e1u,0xa8c10de0u,0xacc10de1u,0x17ffff9eu,0x91400369u,
    0xf9400129u,0x94000000u,
};
inline constexpr uint32_t pad[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xf80003a1u,0xf80003a2u,0xf8400040u,0xb40000a0u,0x9100c2c0u,
    0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000061u,
    0xf9400362u,0x94000000u,0x91400370u,0xf9400210u,0xf90001f0u,0xf9400364u,0x94000000u,0xf84003a2u,
    0xf8400041u,0xd34c7c21u,0xd2800011u,0xeb11003fu,0x540001a1u,0xf9400340u,0xf9400000u,0xf9400370u,
    0x6b10001fu,0x54000081u,0x91400362u,0xf9400042u,0x94000000u,0xaa0003e1u,0xf9400364u,0x94000000u,
    0x14000015u,0xd2800011u,0xeb11003fu,0x54000181u,0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,
    0x54000081u,0x91400362u,0xf9400042u,0x94000000u,0xaa0003e1u,0x94000000u,0x14000007u,0xd2800011u,
    0xeb11003fu,0x54000081u,0xf84003a1u,0xaa0003e3u,0x94000000u,0x9100c2c0u,0xaa1d03efu,0xa8c179fdu,
    0xd65f03c0u,
};
inline constexpr uint32_t linear[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xf8400040u,0xd34c7c00u,0xf80003a0u,0xd2800011u,0xeb11001fu,
    0x540001e1u,0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000081u,0x91400362u,0xf9400042u,
    0x94000000u,0x9100c2d0u,0xf90001f0u,0xaa0003e1u,0x91400364u,0xf9400084u,0x94000000u,0xf84003a0u,
    0xd2800011u,0xeb11001fu,0x54000161u,0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000081u,
    0x91400362u,0xf9400042u,0x94000000u,0xaa0003e1u,0x94000000u,0x9100c2c0u,0xaa1d03efu,0xa8c179fdu,
    0xd65f03c0u,
};
inline constexpr uint32_t stack[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xf8400040u,0xd34c7c00u,0xf80003a0u,0xd2800011u,0xeb11001fu,
    0x54000181u,0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000081u,0x91400362u,0xf9400042u,
    0x94000000u,0xaa0003e1u,0xf9400364u,0x94000000u,0xf84003a0u,0xd2800011u,0xeb11001fu,0x54000161u,
    0xf9400340u,0xf9400000u,0xf9400370u,0x6b10001fu,0x54000081u,0x91400362u,0xf9400042u,0x94000000u,
    0xaa0003e1u,0x94000000u,0x9100c2c0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,
};
inline constexpr uint32_t grid[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xf8400060u,0xb8400061u,0x8b1c8021u,0xb4000de0u,0x9ac00c44u,
    0xb4000ea0u,0x9ac00c46u,0x9b0088c5u,0xeb1f00bfu,0x54000f4bu,0xf9400370u,0x6b10003fu,0x540005a1u,
    0xb8400060u,0x8b1c8000u,0xb8400061u,0x8b1c8021u,0xd27c0022u,0x6b00005fu,0x54000201u,0xb8400060u,
    0x8b1c8000u,0xfc400002u,0xfc400063u,0x1e633844u,0x91000481u,0x9e620022u,0x1e610843u,0x1e633882u,
    0xfc400063u,0x9e620084u,0x1e630885u,0x1e653843u,0x4ea31c62u,0x1400000bu,0xb8400060u,0x8b1c8000u,
    0xfc400002u,0xfc400063u,0x1e632844u,0xfc400062u,0x1e622823u,0x9e620082u,0x1e630845u,0x1e652882u,
    0xfc400003u,0xfc400064u,0x1e642865u,0xfc400063u,0x1e632804u,0x9e6200a3u,0x1e640866u,0x1e6628a3u,
    0x4ea31c7fu,0x4ea21c43u,0x4ebf1fe2u,0x14000028u,0xb8400060u,0x8b1c8000u,0x37200200u,0xb8400060u,
    0x8b1c8000u,0xfc400002u,0xfc400063u,0x1e633844u,0x910004a1u,0x9e620022u,0x1e610843u,0x1e633882u,
    0xfc400063u,0x9e6200a4u,0x1e630885u,0x1e653843u,0x4ea31c62u,0x1400000bu,0xb8400060u,0x8b1c8000u,
    0xfc400002u,0xfc400063u,0x1e632844u,0xfc400062u,0x1e622823u,0x9e6200a2u,0x1e630845u,0x1e652882u,
    0xfc400003u,0xfc400064u,0x1e642865u,0xfc400063u,0x1e632804u,0x9e620083u,0x1e640866u,0x1e6628a3u,
    0x4ea31c7fu,0x4ea21c43u,0x4ebf1fe2u,0xfc0003a3u,0xfc0003a2u,0x1e612864u,0xfc0003a4u,0x1e602841u,
    0xfc0003a1u,0x94000000u,0xfc4003a0u,0xfc000000u,0xfc4003a0u,0xfc000000u,0xfc4003a0u,0xfc000000u,
    0xfc4003a0u,0xfc000000u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0xadbf05e0u,0xa9bf0de2u,0xa9bf05e0u,
    0xf9400345u,0xd2800004u,0xf940035eu,0xd63f03c0u,0xd4200000u,0xadbf05e0u,0xa9bf11e3u,0xa9bf09e1u,
    0xf81f8de0u,0xf9400345u,0xd2800004u,0xf940035eu,0xd63f03c0u,0xd4200000u,0xeb1f001fu,0xcb0000a6u,
    0x8b0000a5u,0x9a85b0c5u,0x17ffff83u,
};
inline constexpr uint32_t item[]={
    0xa9bf79fdu,0xaa0f03fdu,0xaa0203e0u,0xaa0303e2u,0xb8400043u,0x8b1c8063u,0xfc400060u,0xfc400061u,
    0x1e613802u,0xfc400060u,0xfc400061u,0x1e613803u,0xf8400043u,0xf100047fu,0x540000e1u,0x4ea31c60u,
    0x4ea21c41u,0x94000000u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x4ea31c60u,0x4ea21c41u,0xaa0203e3u,
    0xaa0003e2u,0x94000000u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,
};
inline constexpr uint32_t single[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xb8400040u,0x8b1c8000u,0xfc400002u,0xfc400043u,0x1e632844u,
    0xfc0003a4u,0xfc400002u,0xfc400043u,0x1e632845u,0xfc0003a5u,0x1e612882u,0xfc0003a2u,0x1e6028a1u,
    0xfc0003a1u,0x94000000u,0xfc4003a0u,0xfc000000u,0xfc4003a0u,0xfc000000u,0xfc4003a0u,0xfc000000u,
    0xfc4003a0u,0xfc000000u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,
};
inline constexpr uint32_t extent[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xaa0103e0u,0xf80003a1u,0xb8400001u,0x8b1c8021u,0xf9400370u,
    0x6b10003fu,0x54000340u,0xb8400022u,0x8b1c8042u,0x93417c41u,0x36000042u,0xf8400041u,0xf100043fu,
    0x54000061u,0x910082c2u,0x14000005u,0xf1000c3fu,0x910082d0u,0x9100c2d1u,0x9a910202u,0xaa0003e1u,
    0x94000000u,0xf84003a1u,0xfc0003a0u,0x94000000u,0x1e601001u,0x1e610802u,0xfc4003a1u,0x1e622820u,
    0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x91400369u,0xf9400129u,0x94000000u,
};
inline constexpr uint32_t padding[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0xaa0103e0u,0xf80003a1u,0xb8400001u,0x8b1c8021u,0xf9400370u,
    0x6b10003fu,0x54000600u,0x94000000u,0x362000a0u,0x1e63d000u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,
    0xf84003a0u,0xb8400001u,0x8b1c8021u,0xb8400002u,0x8b1c8042u,0x6b16005fu,0x540004c0u,0x94000000u,
    0xaa0003e1u,0xf84003a0u,0xf80003a1u,0xb8400002u,0x8b1c8042u,0xb8400040u,0x8b1c8000u,0x93417c02u,
    0x36000040u,0xf8400002u,0xf100045fu,0x54000060u,0xf1000c5fu,0x54000081u,0x94000000u,0xaa0003e1u,
    0x14000003u,0x94000000u,0xaa0003e1u,0xf84003a2u,0xf8400020u,0xd34c7c00u,0xd100001eu,0xf87e7abeu,
    0xd63f03c0u,0xf84003a0u,0xfc400001u,0x1e610802u,0x1e601001u,0x1e611840u,0xaa1d03efu,0xa8c179fdu,
    0xd65f03c0u,0x91400369u,0xf9400129u,0x94000000u,0x94000000u,
};
inline constexpr uint32_t index[]={
    0xa9bf79fdu,0xaa0f03fdu,0xd10001efu,0x1e614001u,0xfc400020u,0x1e601822u,0x1e622040u,0x540005e6u,
    0x9e700043u,0x935efc70u,0xeb83fe1fu,0x54000561u,0xd37ff863u,0xf80003a3u,0xb8400020u,0x8b1c8000u,
    0xb8400004u,0x8b1c8084u,0xf80003a4u,0x6b16009fu,0x540005a0u,0xaa0403e0u,0xaa1603e2u,0xaa1603e1u,
    0xf8400004u,0xd34c7c84u,0xd2800011u,0xeb11009fu,0x540000c0u,0x91400368u,0xf9400108u,0x91400363u,
    0xf9400063u,0x94000000u,0xf84003a0u,0xb8400001u,0x8b1c8021u,0xf8400022u,0x937f7840u,0xeb80045fu,
    0x54000060u,0x94000000u,0xf8000002u,0xf84003a1u,0xaa0003e3u,0xd2800002u,0x94000000u,0x93417c01u,
    0x36000040u,0xf8400001u,0xaa0103e0u,0xaa1d03efu,0xa8c179fdu,0xd65f03c0u,0x3c9f0de2u,0xf81f8de1u,
    0x1e604040u,0xd2800000u,0xf940037eu,0xf84003deu,0xd63f03c0u,0xaa0003e3u,0xf84085e1u,0x3cc105e2u,
    0x17ffffcdu,0x94000000u,
};
inline constexpr uint32_t inverse[]={
    0xcb0203e0u,0xfc400021u,0x9e620002u,0x1e610840u,0xd65f03c0u,
};
inline constexpr auto start_producer_args=insert_word(start_producer,13,0xf9400364u);
// Once _RecentsTaskListState's field offset crosses imm9's +255 ceiling,
// Dart expands LDUR into MOVZ x17, #off + register-offset LDR in both readers.
inline constexpr auto extent_wide=widen_field_load(extent,10,0xb8716822u);
inline constexpr auto padding_wide=widen_field_load(padding,29,0xb8716840u);
// 8.01.03.1675 ScrollStart notification producer: the 1383 args variant (88 words) with
// `sub x30,x30,#0` compiled as `movz x17,#imm; add x30,x30,x17` (one extra word) and the
// B.cond at word 9 moved by one instruction. 89 words; the factory call and the three
// decoded fields are shifted by one extra word (prod_arg=2 below).
inline constexpr auto start_producer_1675=[] {
    const auto args=insert_word(start_producer,13,0xf9400364u);
    std::array<uint32_t,std::size(args)+1> out{};
    for(size_t i=0;i<14;++i)out[i]=args[i];
    out[9]=0x540009c0u;
    out[14]=0xd2800011u; // movz x17, #imm
    out[15]=0x8b11001eu; // add x30, x30, x17
    for(size_t i=15;i<std::size(args);++i)out[i+1]=args[i];
    return out;
}();
} // namespace shapes

inline std::optional<Plan> resolve_legacy(const features::Code& code) {
    using namespace home_dynamic;
    const auto unique=[&](const auto& shape)->const features::Function* {
        const features::Function* found=nullptr;
        for(const auto& f:code.functions())if(shapes::matches(f.words,shape)){
            if(found)return nullptr;found=&f;
        }
        return found;
    };
    const auto phone=unique(shapes::phone),pad=unique(shapes::pad),linear=unique(shapes::linear),stack=unique(shapes::stack);
    const auto grid=unique(shapes::grid),item=unique(shapes::item),single=unique(shapes::single);
    const auto extent=unique(shapes::extent),padding=unique(shapes::padding);
    const auto index=unique(shapes::index),inverse=unique(shapes::inverse);
    const auto start_producer=unique(shapes::start_producer);
    if(!phone||!pad||!linear||!stack||!grid||!item||!single||!extent||!padding||!index||!inverse||!start_producer)return {};
    const auto call=[](const features::Function& f,size_t i){uint32_t to=0;
        return target(f.words[i],f.va+uint32_t(i*4),to)?to:0;};
    Plan p;
    p.sites={phone->va,pad->va,linear->va,stack->va,grid->va,extent->va+31*4,index->va};
    p.begin=call(*phone,42);p.end=call(*phone,56);
    Body begin,end;
    if(!code.body(p.begin,begin)||!code.body(p.end,end)||!shapes::matches(begin,shapes::begin)||!shapes::matches(end,shapes::end)
        ||imm9(begin[18])!=imm9(begin[26])||imm9(end[5])!=imm9(end[13])||imm9(begin[18])!=imm9(end[5]))return {};
    if(!p.begin||!p.end||p.begin==p.end||call(*pad,39)!=p.begin||call(*pad,53)!=p.end
        ||call(*linear,22)!=p.begin||call(*linear,36)!=p.end||call(*stack,19)!=p.begin||call(*stack,33)!=p.end
        ||call(*item,25)!=grid->va||call(*item,17)!=single->va||call(*extent,27)!=padding->va)return {};
    p.item=item->va;p.single=single->va;p.padding=padding->va;p.inverse=inverse->va;
    const auto classes=[](const Body& b){std::vector<uint32_t> out;
        for(size_t i=0;i+2<b.size();++i)if(movz(b[i],17)&&(b[i+1]&0xfffffc1fu)==0xeb11001fu
            &&(b[i+2]&0xff00001fu)==0x54000001u)out.push_back(zimm(b[i]));
        return out;
    };
    const auto ids=classes(phone->words);
    if(ids.size()!=3||classes(pad->words)!=ids
        ||classes(linear->words)!=std::vector<uint32_t>{ids[0],ids[1]}
        ||classes(stack->words)!=std::vector<uint32_t>{ids[0],ids[1]}
        ||ids[0]==ids[1]||ids[1]==ids[2]||ids[0]==ids[2])return {};
    p.start_cid=ids[0];p.end_cid=ids[1];p.update_cid=ids[2];
    const auto& b=phone->words;
    p.depth=imm9(b[5]);p.metrics=imm9(b[63]);p.pixels=imm9(b[65]);p.payload=imm9(b[77]);
    p.start_producer=start_producer->va;p.start_factory=call(*start_producer,39);
    Body factory;uint32_t start_tag=0;
    if(!p.start_factory||p.start_factory!=call(*start_producer,71)||!code.prefix(p.start_factory,3,factory)
        ||!tag(factory,start_tag)||(factory[2]&0xfc000000u)!=0x14000000u||(start_tag>>12)!=p.start_cid)return {};
    p.drag_details=imm9(start_producer->words[74]);
    const uint32_t notification_size=((start_tag>>8)&15)*16;
    if(!field(p.drag_details)||p.drag_details==p.metrics||p.drag_details==p.depth
        ||uint32_t(p.drag_details+5)>notification_size||p.metrics!=imm9(start_producer->words[76])
        ||p.depth!=imm9(start_producer->words[79]))return {};
    // The notification's boxed pixel double is produced by the same verified
    // Double allocator/store layout used twice by this actual consumer.
    const uint32_t tag=zimm(b[87])|(zimm(b[88])<<16),other=zimm(b[97])|(zimm(b[98])<<16);
    p.double_cid=tag>>12;
    if(!tag||tag!=other||((tag>>8)&15)!=1||p.payload+9>16||p.payload!=imm9(b[90])||p.payload!=imm9(b[100])
        ||p.depth!=imm9(pad->words[5])||!field(p.depth)||!field(p.metrics)||!field(p.pixels)||!field(p.payload))return {};
    p.axis=imm9(grid->words[4]);p.horizontal_pool=uoff(grid->words[13]);p.spacing=imm9(grid->words[43]);
    p.stack_extent=imm9(index->words[4]);
    if(!field(p.axis)||!field(p.spacing)||!field(p.stack_extent)
        ||p.spacing!=imm9(grid->words[32])||p.spacing!=imm9(grid->words[91])||p.stack_extent!=imm9(inverse->words[1])
        ||!p.horizontal_pool)return {};
    unsigned callers=0;
    for(const auto& f:code.functions()){
        unsigned edges=0;
        for(size_t i=0;i<f.words.size();++i)edges+=call(f,i)==index->va;
        if(edges){if(edges!=2||!frame_size(f.words))return {};if(++callers!=1)return {};}
    }
    if(callers!=1)return {};
    return p;
}

// The tracker-based grid notifications no longer call the old recents controller.
// Admit this complete grid family independently; append the shared list/stack
// family only after proving its notification owner and both extent producers.
inline std::optional<Plan> resolve_tracker_grid(const features::Code& code) {
    using namespace home_dynamic;
    struct VariantMatch {
        const features::Function* fn=nullptr;
        bool v2=false;
        bool v3=false; // 8.01.03.1675 producer: two extra words before the factory call
        explicit operator bool()const{return fn!=nullptr;}
        const features::Function* operator->()const{return fn;}
        const features::Function& operator*()const{return *fn;}
    };
    const auto unique=[&](const auto& shape)->const features::Function* {
        const features::Function* found=nullptr;
        for(const auto& f:code.functions())if(shapes::matches(f.words,shape)){
            if(found)return nullptr;found=&f;
        }
        return found;
    };
    const auto unique_pair=[&](std::span<const uint32_t> v1,std::span<const uint32_t> v2)->VariantMatch {
        VariantMatch out;
        for(const auto& f:code.functions()){
            const bool m1=shapes::matches(f.words,v1);
            const bool m2=!m1&&shapes::matches(f.words,v2);
            if(!m1&&!m2)continue;
            if(out.fn)return {};
            out={&f,m2};
        }
        return out;
    };
    const auto phone=unique_pair(shapes::phone_tracker,shapes::phone_tracker_args);
    const auto pad=unique_pair(shapes::pad_tracker,shapes::pad_tracker_args);
    const auto begin=unique_pair(shapes::tracker_begin,shapes::tracker_begin_args);
    // The absent start-time arm now loads zero rather than Dart's -1
    // sentinel. Count matches across all variants so mixed-generation duplicates fail.
    constexpr auto end_zero=[] {
        auto shape=std::to_array(shapes::tracker_end);
        shape[39]=0xd2800002u; // movz x2, #0 (require zero, not any immediate)
        return shape;
    }();
    VariantMatch end;
    for(const auto& f:code.functions()) {
        const bool m_v1=shapes::matches(f.words,shapes::tracker_end)
            ||(f.words.size()==end_zero.size()&&f.words[39]==end_zero[39]&&shapes::matches(f.words,end_zero));
        const bool m_v2=!m_v1&&f.words.size()==std::size(shapes::tracker_end_args)
            &&f.words[66]==0xd2800002u&&shapes::matches(f.words,shapes::tracker_end_args);
        if(!m_v1&&!m_v2)continue;
        if(end.fn)return {};
        end={&f,m_v2};
    }
    const auto grid=unique(shapes::grid),item=unique(shapes::item),single=unique(shapes::single);
    // The producer has three generations: v1 (87 words), the args variant shared by
    // 8.01.03.1383 (88 words) and the 8.01.03.1675 form (89 words). Count matches
    // across all variants so mixed-generation duplicates fail.
    VariantMatch producer;
    for(const auto& f:code.functions()){
        const bool m1=shapes::matches(f.words,shapes::start_producer);
        const bool m2=!m1&&shapes::matches(f.words,shapes::start_producer_args);
        const bool m3=!m1&&!m2&&shapes::matches(f.words,shapes::start_producer_1675);
        if(!m1&&!m2&&!m3)continue;
        if(producer.fn)return {};
        producer={&f,m2,m3};
    }
    if(!phone||!pad||!begin||!end||!grid||!item||!single||!producer)return {};
    if(phone.v2!=end.v2||pad.v2!=end.v2)return {};
    const size_t end_arg=end.v2?1:0;
    const size_t end_prologue=end.v2?15:0;
    const size_t prod_arg=producer.v3?2:(producer.v2?1:0);
    const auto call=[](const features::Function& f,size_t i){uint32_t to=0;
        return target(f.words[i],f.va+uint32_t(i*4),to)?to:0;};
    if(call(*phone,34)!=begin->va||call(*phone,41+end_arg)!=end->va
        ||call(*pad,31)!=begin->va||call(*pad,38+end_arg)!=end->va
        ||call(*item,25)!=grid->va||call(*item,17)!=single->va)return {};
    // Both dispatchers pass the very same original pooled tracker to begin/end.
    const auto& b=phone->words;const auto& a=pad->words;
    for(auto at:{32u,39u})if(b[at]!=b[32]||b[at+1]!=b[33])return {};
    for(auto at:{29u,36u})if(a[at]!=b[32]||a[at+1]!=b[33])return {};
    // The tracker methods read the same lazy singleton and initializer; their
    // original scenario-state checks and all managed calls remain in place.
    for(auto i:{5u,6u,10u,11u})if(begin->words[i]!=end->words[i+end_prologue])return {};
    if(!call(*begin,12)||call(*begin,12)!=call(*end,12+end_prologue))return {};
    const auto classes=[](const Body& words){std::vector<uint32_t> ids;
        for(size_t i=0;i+2<words.size();++i)if(movz(words[i],17)
            &&(words[i+1]&0xfffffc1fu)==0xeb11001fu
            &&(words[i+2]&0xff00001fu)==0x54000001u)ids.push_back(zimm(words[i]));
        return ids;
    };
    const auto ids=classes(b);
    if(ids.size()!=3||classes(a)!=ids||ids[0]==ids[1]||ids[0]==ids[2]||ids[1]==ids[2])return {};
    Plan p;p.site_mask=(1u<<0)|(1u<<1)|(1u<<4);
    p.sites={phone->va,pad->va,0,0,grid->va,0,0};
    p.begin=begin->va;p.end=end->va;p.item=item->va;p.single=single->va;
    p.start_cid=ids[0];p.end_cid=ids[1];p.update_cid=ids[2];
    p.depth=imm9(b[5]);p.metrics=imm9(b[48+end_arg]);p.pixels=imm9(b[50+end_arg]);p.payload=imm9(b[62+end_arg]);
    if(p.depth!=imm9(a[5])||!field(p.depth)||!field(p.metrics)||!field(p.pixels)||!field(p.payload))return {};
    p.start_producer=producer->va;p.start_factory=call(*producer,39+prod_arg);
    Body factory;uint32_t start_tag=0;
    if(!p.start_factory||p.start_factory!=call(*producer,71+prod_arg)||!code.prefix(p.start_factory,3,factory)
        ||!tag(factory,start_tag)||(factory[2]&0xfc000000u)!=0x14000000u
        ||(start_tag>>12)!=p.start_cid)return {};
    p.drag_details=imm9(producer->words[74+prod_arg]);
    const uint32_t notification_size=((start_tag>>8)&15)*16;
    if(!field(p.drag_details)||p.drag_details==p.metrics||p.drag_details==p.depth
        ||uint32_t(p.drag_details+5)>notification_size||p.metrics!=imm9(producer->words[76+prod_arg])
        ||p.depth!=imm9(producer->words[79+prod_arg]))return {};
    const uint32_t double_tag=zimm(b[72+end_arg])|(zimm(b[73+end_arg])<<16);
    if(!double_tag||double_tag!=(zimm(b[82+end_arg])|(zimm(b[83+end_arg])<<16))||((double_tag>>8)&15)!=1
        ||p.payload+9>16||p.payload!=imm9(b[75+end_arg])||p.payload!=imm9(b[85+end_arg]))return {};
    p.double_cid=double_tag>>12;
    p.axis=imm9(grid->words[4]);p.horizontal_pool=uoff(grid->words[13]);p.spacing=imm9(grid->words[43]);
    if(!field(p.axis)||!field(p.spacing)||!p.horizontal_pool||p.spacing!=imm9(grid->words[32])
        ||p.spacing!=imm9(grid->words[91]))return {};
    // The newer AOT shares the list/stack notification owner. It still receives
    // UPDATE notifications, although the original body only handles start/end.
    // Both layouts now use one feedback session and their actual rendered
    // extent producer publishes into that same lane. Grid lanes stay separate.
    const auto list=unique_pair(shapes::shared_list_tracker,shapes::shared_list_tracker_args);
    const auto extent=unique_pair(shapes::extent,shapes::extent_wide);
    const auto padding=unique_pair(shapes::padding,shapes::padding_wide);
    const auto index=unique(shapes::index),inverse=unique(shapes::inverse);
    if(list&&extent&&padding&&index&&inverse&&list.v2==end.v2&&extent.v2==padding.v2) {
        const size_t wide=extent.v2?1:0;
        const int32_t extent_field=extent.v2?int32_t(zimm(extent->words[10])):imm9(extent->words[10]);
        const int32_t padding_field=padding.v2?int32_t(zimm(padding->words[29])):imm9(padding->words[29]);
        const bool same_field=field(extent_field)&&extent_field==padding_field&&(!extent.v2||extent_field>255);
        if(same_field&&classes(list->words)==std::vector<uint32_t>{ids[0],ids[1]}
            &&call(*list,11)==begin->va&&call(*list,18+end_arg)==end->va&&call(*extent,27+wide)==padding->va
            &&list->words[9]==b[32]&&list->words[10]==b[33]
            &&list->words[16]==b[32]&&list->words[17]==b[33]
            &&field(imm9(index->words[4]))&&imm9(index->words[4])==imm9(inverse->words[1])) {
            unsigned callers=0;bool linked=true;
            for(const auto& f:code.functions()){
                unsigned edges=0;for(size_t i=0;i<f.words.size();++i)edges+=call(f,i)==index->va;
                if(edges){if(edges!=2||!frame_size(f.words)){linked=false;break;}++callers;}
            }
            if(linked&&callers==1){
                p.shared_list=true;p.site_mask|=(1u<<2)|(1u<<5)|(1u<<6);
                p.sites[2]=list->va;p.sites[5]=extent->va+uint32_t((31+wide)*4);p.sites[6]=index->va;
                p.padding=padding->va;p.inverse=inverse->va;p.stack_extent=imm9(index->words[4]);
            }
        }
    }
    return p;
}
inline std::optional<Plan> resolve(const features::Code& code) {
    if(auto legacy=resolve_legacy(code))return legacy;
    return resolve_tracker_grid(code);
}
} // namespace home_layout::haptic
