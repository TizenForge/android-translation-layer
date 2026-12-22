#pragma once

#include <cstdint>

#include <jni.h>

#pragma GCC visibility push(hidden)

namespace surface {

constexpr int64_t frame_interval_ns = 16666667;

// The time of the next vsync that a receiver of the main thread or the renderer waits for, or -1.
int64_t vsync_deadline();
void vsync_swapped();
// Main thread only. Sends the vsync to the Choreographer and runs the animations of the renderer when it is time.
void vsync_dispatch(JNIEnv *env);

}

#pragma GCC visibility pop
