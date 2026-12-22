#pragma once

#include <EGL/egl.h>

namespace android {

inline int egl_get_init_count(EGLDisplay display) { return eglQueryString(display, EGL_VERSION) ? 1 : 0; }

}
