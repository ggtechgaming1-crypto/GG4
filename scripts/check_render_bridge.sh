#!/usr/bin/env bash
# Host ELF smoke test. Checks symbol forwarding and real waits, not Android's
# classloader namespace or the behavior of individual guest titles.
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cxx=${CXX:-g++}
cat > "$tmp/jni.h" <<'JNI'
#pragma once
using jboolean = bool;
using jint = int;
using jclass = void*;
using jstring = const char*;
struct JNIEnv { jstring NewStringUTF(const char* text) { static thread_local char out[128]; std::snprintf(out, sizeof(out), "%s", text); return out; } };
#define JNIEXPORT __attribute__((visibility("default")))
#define JNICALL
#define JNI_TRUE true
#define JNI_FALSE false
JNI
cat > "$tmp/core.cpp" <<'CORE'
#include <cstdint>
namespace Libraries {
namespace GnmDriver {
int sceGnmSubmitCommandBuffersForWorkload(unsigned, unsigned count,
    const unsigned**, unsigned*, const unsigned**, unsigned*) {
    return count == 1 ? 17 : -1;
}
int sceGnmSubmitDone() { return 0; }
}
namespace VideoOut { struct BufferAttributeGroup {}; }
}
namespace Vulkan {
class Presenter {
public:
    void* PrepareFrame(const Libraries::VideoOut::BufferAttributeGroup&, unsigned long);
};
void* Presenter::PrepareFrame(const Libraries::VideoOut::BufferAttributeGroup&, unsigned long address) {
    return address == 42 ? this : nullptr;
}
}
extern "C" int render_one() {
    unsigned word=0, size=4;
    const unsigned* commands=&word;
    const int r = Libraries::GnmDriver::sceGnmSubmitCommandBuffersForWorkload(1,1,&commands,&size,nullptr,nullptr);
    const int done = Libraries::GnmDriver::sceGnmSubmitDone();
    Vulkan::Presenter p;
    return r == 17 && done == 0 && p.PrepareFrame({},42) != nullptr ? 0 : -1;
}
CORE
cat > "$tmp/test.cpp" <<'TEST'
#include <cassert>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include "jni.h"
int main(int argc, char** argv) {
    assert(argc == 3);
    void* bridge = dlopen(argv[1], RTLD_NOW | RTLD_GLOBAL);
    if (!bridge) { std::fprintf(stderr, "%s\n", dlerror()); return 1; }
    void* core = dlopen(argv[2], RTLD_NOW | RTLD_LOCAL);
    if (!core) { std::fprintf(stderr, "%s\n", dlerror()); return 1; }
    auto start = reinterpret_cast<bool (*)(JNIEnv*, jclass, int)>(
        dlsym(bridge,"Java_com_ggtech_pgps4_RenderFrameMonitor_nativeStart"));
    auto stats = reinterpret_cast<const char* (*)(JNIEnv*, jclass)>(
        dlsym(bridge,"Java_com_ggtech_pgps4_RenderFrameMonitor_nativeStats"));
    auto frame = reinterpret_cast<int (*)()>(dlsym(core,"render_one"));
    JNIEnv env;
    assert(start && stats && frame && start(&env,nullptr,30));
    auto time = std::chrono::steady_clock::now();
    for (int n=0;n<8;++n) assert(frame() == 0);
    assert(std::chrono::steady_clock::now() - time >= std::chrono::milliseconds(225));
    float fps{}, ms{}, done{};
    unsigned long long boundaries{}, paced{};
    assert(std::sscanf(stats(&env,nullptr), "%f|%f|%f|%llu|%llu", &fps,&ms,&done,&boundaries,&paced) == 5);
    assert(fps > 10 && fps <= 31 && done > 10 && boundaries == 8 && paced == 7);
    assert(start(&env,nullptr,0));
    for (int n=0;n<8;++n) assert(frame() == 0);
    assert(std::sscanf(stats(&env,nullptr), "%f|%f|%f|%llu|%llu", &fps,&ms,&done,&boundaries,&paced) == 5);
    assert(boundaries == 8 && paced == 0);
}
TEST
"$cxx" -std=c++20 -Wall -Wextra -Werror -I app/src/main/cpp scripts/check_render_meter.cpp -o "$tmp/meter"
"$tmp/meter"
"$cxx" -std=c++20 -Wall -Wextra -Werror -include cstdio -fPIC -shared -Wl,-z,global -I "$tmp" \
    app/src/main/cpp/gg4_render_pacing.cpp -o "$tmp/libgg4_render_pacing.so" -ldl
"$cxx" -std=c++20 -fPIC -shared -Wl,-soname,libbachata_native_runtime.so \
    "$tmp/core.cpp" -o "$tmp/libbachata_native_runtime.so"
"$cxx" -std=c++20 -Wall -Wextra -Werror -I "$tmp" "$tmp/test.cpp" -o "$tmp/test" -ldl
LD_LIBRARY_PATH="$tmp" "$tmp/test" "$tmp/libgg4_render_pacing.so" "$tmp/libbachata_native_runtime.so"
echo "Render meter, forwarding, 30-FPS wait, and Auto tests passed"
