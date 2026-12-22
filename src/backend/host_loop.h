#pragma once

#include <jni.h>

#pragma GCC visibility push(hidden)

namespace atl {

/* Waits as Looper::pollOnce and runs the host: input, vsync, the renderer and the composite. MessageQueue calls it,
   so each loop of the main thread runs the host. Returns false on the other threads. An exception of the Java code stays pending. */
bool poll_host(JNIEnv *env, int timeout_ms);

}

#pragma GCC visibility pop
