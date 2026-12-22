#pragma once

#define EGL_EGLEXT_PROTOTYPES
#include <EGL/egl.h>
#include <EGL/eglext.h>

/* The EGL functions of the Java classes. EGL10 is for GLSurfaceView: a surface on the display is the window of the host, as for a native app.
   EGL14 is for code that also draws to other windows, so it gets pbuffers only. */

#pragma GCC visibility push(hidden)
EGLBoolean pbuffer_window_choose_config(EGLDisplay display, const EGLint *attribs, EGLConfig *configs, EGLint size, EGLint *count);
EGLBoolean egl10_choose_config(EGLDisplay display, const EGLint *attribs, EGLConfig *configs, EGLint size, EGLint *count);
EGLContext egl10_create_context(EGLDisplay display, EGLConfig config, EGLContext share, const EGLint *attribs);
EGLBoolean egl14_choose_config(EGLDisplay display, const EGLint *attribs, EGLConfig *configs, EGLint size, EGLint *count);
EGLSurface egl14_create_window_surface(EGLDisplay display, EGLConfig config, EGLNativeWindowType window, const EGLint *attribs);
#pragma GCC visibility pop

#ifdef JAVA_EGL10
#define eglChooseConfig egl10_choose_config
#define eglCreateContext egl10_create_context
#endif
#ifdef JAVA_EGL14
#define eglChooseConfig egl14_choose_config
#define eglCreateWindowSurface egl14_create_window_surface
#endif
