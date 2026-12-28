#pragma once

#include <EGL/egl.h>
#include <GLES2/gl2.h>

#include <algorithm>
#include <cstring>
#include <map>
#include <string>
#include <memory>
#include <mutex>
#include <vector>

#include "backend.h"

struct ANativeWindow;

/* A window surface that is not the window of the host is a pbuffer. Each swap reads it back and posts the pixels to the queue of the window. */

#define REAL(name) static auto real_##name = egl_impl::real<decltype(&::name)>(#name)

namespace __attribute__((visibility("hidden"))) egl_impl {

template <typename F> F real(const char *name) { return reinterpret_cast<F>(real_egl_symbol(name)); }

EGLSurface create_window_pbuffer(EGLDisplay display, EGLConfig config, ANativeWindow *window, const EGLint *attribs = nullptr);
// Returns false when the surface is not a window pbuffer.
bool swap_window_pbuffer(EGLSurface surface, EGLBoolean *result);
bool set_presentation_time(EGLSurface surface, int64_t time);
void forget_window_pbuffer(EGLSurface surface);
// Sets the alpha of the current window surface to 1, because an app can leave any alpha in an opaque window.
void fill_alpha();

// The error of a call that did not reach the real library. The next call replaces it.
extern thread_local EGLint own_error;

}
