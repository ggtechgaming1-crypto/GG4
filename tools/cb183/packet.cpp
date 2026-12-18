#include <cassert>
#include <cstdio>
#include <vector>
#include "video_core/amdgpu/pm4_packet.h"
int main() {
    std::vector<u32> raw(16384+7,0);
    for(u32 n=3;n<=16384;++n) {
        raw[0]=0xc0001000u|((n-2)<<16);
        raw[1]=0;
        raw[n]=0xc0053c00u;
        raw[n+1]=0x13;
        raw[n+4]=2;
        raw[n+5]=0xffffffff;
        auto buf=std::span<const u32>(raw).first(n+7);
        assert(AmdGpu::Pm4PacketFits(buf));
        assert(!AmdGpu::Pm4PacketFits(buf.first(n-1)));
        const auto next=buf.subspan(AmdGpu::Pm4PacketDwords(buf.front()));
        assert(next.size()==7&&next.front()==0xc0053c00u&&next[4]==2);
        assert(AmdGpu::Pm4PacketDwords(next.front())==7);
    }
    puts("16382 NOP packet lengths, truncated inputs, and following WAIT_REG_MEM passed");
}
