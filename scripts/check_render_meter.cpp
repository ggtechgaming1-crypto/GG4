#include "gg4_render_meter.h"
#include <cassert>

int main() {
    gg4::RenderPace p{};
    p.target = 30;
    auto now = gg4::kNano;
    assert(p.deadline(now) == now);
    p.previous = now;
    assert(p.deadline(now + 1000) == now + 1000); // Another batch within the same frame.
    p.done();
    assert(p.deadline(now + 1000) == now + gg4::kNano / 30);
    assert(p.boundaries == 1 && p.paced == 1);
    p.done();
    assert(p.deadline(now + gg4::kNano) == now + gg4::kNano); // No catch-up wait.
    p.done();
    p.target = 0;
    assert(p.deadline(now) == now && p.paced == 1);
    gg4::RenderMeter m{};
    for (int n = 0; n < 90; ++n) m.enter(now + n * (gg4::kNano / 30));
    auto end = now + 89 * (gg4::kNano / 30);
    assert(m.rate(end) > 29.9 && m.rate(end) < 30.1);
    assert(m.rate(end + gg4::kNano) == 0.0);
}
