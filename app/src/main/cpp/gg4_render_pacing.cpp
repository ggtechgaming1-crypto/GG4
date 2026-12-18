#include "gg4_render_meter.h"
#include <jni.h>

#include <atomic>
#include <chrono>
#include <cstdio>
#include <dlfcn.h>
#include <mutex>
#include <thread>
#include <utility>

namespace {
constexpr char kCore[] = "libbachata_native_runtime.so";
// The signatures here match the pinned CB183 runtime exported functions.
// The two opaque pointers are ABI-level references to the core's objects.
constexpr char kSubmit[] = "_ZN9Libraries9GnmDriver37sceGnmSubmitCommandBuffersForWorkloadEjjPPKjPjS3_S4_";
constexpr char kDone[] = "_ZN9Libraries9GnmDriver16sceGnmSubmitDoneEv";
constexpr char kPrepare[] = "_ZN6Vulkan9Presenter12PrepareFrameERKN9Libraries8VideoOut20BufferAttributeGroupEm";
using Submit = int32_t (*)(uint32_t, uint32_t, const uint32_t**, uint32_t*, const uint32_t**, uint32_t*);
using Done = int32_t (*)();
using Prepare = void* (*)(void*, const void*, uint64_t);
std::atomic<Submit> submit_original{};
std::atomic<Done> done_original{};
std::atomic<Prepare> prepare_original{};
std::atomic<bool> enabled{};
std::mutex prepare_lock;
std::mutex pace_lock;
std::mutex meter_lock;
gg4::RenderPace pacer;
gg4::RenderMeter render_meter;
gg4::RenderMeter done_meter;

int64_t now_ns() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}
template<class T>
T get_core_symbol(const char* name) {
    auto* handle = dlopen(kCore, RTLD_NOW | RTLD_NOLOAD);
    if (!handle) return nullptr;
    const auto ptr = reinterpret_cast<T>(dlsym(handle, name));
    dlclose(handle); // The Java runtime class owns the actual core lifetime.
    return ptr;
}
template<class T>
T choose_original(std::atomic<T>& var, const char* name, T hook) {
    auto p = var.load(std::memory_order_acquire);
    if (p) return p;
    const auto candidate = get_core_symbol<T>(name);
    if (!candidate || candidate == hook) return nullptr;
    var.store(candidate, std::memory_order_release);
    return candidate;
}
} // namespace

#define GG4_EXPORT extern "C" __attribute__((visibility("default")))

GG4_EXPORT int32_t gg4_submit(uint32_t, uint32_t, const uint32_t**, uint32_t*, const uint32_t**, uint32_t*)
    asm("_ZN9Libraries9GnmDriver37sceGnmSubmitCommandBuffersForWorkloadEjjPPKjPjS3_S4_");
GG4_EXPORT int32_t gg4_done() asm("_ZN9Libraries9GnmDriver16sceGnmSubmitDoneEv");
GG4_EXPORT void* gg4_prepare(void*, const void*, uint64_t)
    asm("_ZN6Vulkan9Presenter12PrepareFrameERKN9Libraries8VideoOut20BufferAttributeGroupEm");

int32_t gg4_submit(uint32_t workload, uint32_t count, const uint32_t** dcb, uint32_t* dcb_size,
                   const uint32_t** ccb, uint32_t* ccb_size) {
    const auto call = choose_original(submit_original, kSubmit, &gg4_submit);
    if (!call) return -1;
    if (count > 0 && dcb && dcb_size && enabled.load(std::memory_order_relaxed)) {
        std::lock_guard lk(pace_lock);
        // Hold the small state lock across the pre-submit wait so two producer
        // threads cannot both start the next batch before its deadline.
        const auto now = now_ns();
        const auto deadline = pacer.deadline(now);
        if (deadline > now) std::this_thread::sleep_for(std::chrono::nanoseconds(deadline - now));
        pacer.previous = now_ns();
    }
    return call(workload, count, dcb, dcb_size, ccb, ccb_size);
}

int32_t gg4_done() {
    const auto call = choose_original(done_original, kDone, &gg4_done);
    if (!call) return -1;
    const auto done = call();
    if (done == 0 && enabled.load(std::memory_order_relaxed)) {
        { std::lock_guard lk(pace_lock); pacer.done(); }
        { std::lock_guard lk(meter_lock); done_meter.enter(now_ns()); }
    }
    return done;
}

void* gg4_prepare(void* self, const void* attributes, uint64_t address) {
    const auto call = choose_original(prepare_original, kPrepare, &gg4_prepare);
    if (!call) return nullptr;
    auto* frame = call(self, attributes, address);
    if (frame && enabled.load(std::memory_order_relaxed)) {
        std::lock_guard lk(meter_lock);
        render_meter.enter(now_ns());
    }
    return frame;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ggtech_pgps4_RenderFrameMonitor_nativeStart(JNIEnv*, jclass, jint fps) {
    std::lock_guard start(prepare_lock);
    enabled.store(false, std::memory_order_release);
    if (!choose_original(submit_original, kSubmit, &gg4_submit) ||
        !choose_original(done_original, kDone, &gg4_done) ||
        !choose_original(prepare_original, kPrepare, &gg4_prepare)) return JNI_FALSE;
    { std::lock_guard lk(pace_lock); pacer = {}; pacer.target = fps == 30 ? 30 : 0; }
    { std::lock_guard lk(meter_lock); render_meter = {}; done_meter = {}; }
    enabled.store(true, std::memory_order_release);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ggtech_pgps4_RenderFrameMonitor_nativeStats(JNIEnv* env, jclass) {
    const auto now = now_ns();
    double renders{}, done{};
    uint64_t boundaries{}, paced{};
    { std::lock_guard lk(meter_lock); renders = render_meter.rate(now); done = done_meter.rate(now); }
    { std::lock_guard lk(pace_lock); boundaries = pacer.boundaries; paced = pacer.paced; }
    char info[128]{};
    std::snprintf(info, sizeof(info), "%.1f|%.1f|%.1f|%llu|%llu",
        renders, renders > 0.0 ? 1000.0 / renders : 0.0, done,
        static_cast<unsigned long long>(boundaries), static_cast<unsigned long long>(paced));
    return env->NewStringUTF(info);
}
