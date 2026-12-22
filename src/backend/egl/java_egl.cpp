#include "egl/java_egl.h"

#include "egl/egl_common.h"

/* Without a window of the host, each window surface is a pbuffer. A window keeps 8 bits for each color, so a config with more bits is no window config. */
EGLBoolean pbuffer_window_choose_config(EGLDisplay display, const EGLint *attribs, EGLConfig *configs, EGLint size, EGLint *count)
{
	REAL(eglGetConfigAttrib);
	EGLint all = 0;
	if (!egl14_choose_config(display, attribs, nullptr, 0, &all))
		return EGL_FALSE;
	std::vector<EGLConfig> list(all);
	if (!egl14_choose_config(display, attribs, list.data(), all, &all))
		return EGL_FALSE;
	std::erase_if(list, [&](EGLConfig config) {
		EGLint red = 0;
		real_eglGetConfigAttrib(display, config, EGL_RED_SIZE, &red);
		return red > 8;
	});
	*count = configs ? std::min<EGLint>(size, list.size()) : list.size();
	if (configs)
		std::copy_n(list.begin(), *count, configs);
	return EGL_TRUE;
}

EGLBoolean egl10_choose_config(EGLDisplay display, const EGLint *attribs, EGLConfig *configs, EGLint size, EGLint *count)
{
	if (!native_gl_window_config())
		return pbuffer_window_choose_config(display, attribs, configs, size, count);
	REAL(eglChooseConfig);
	return real_eglChooseConfig(display, attribs, configs, size, count);
}

EGLContext egl10_create_context(EGLDisplay display, EGLConfig config, EGLContext share, const EGLint *attribs)
{
	// The window surface is the one of the host, so the context takes its config and not the one the app chose.
	void *window_config = native_gl_window_config();
	return eglCreateContext(display, window_config ? window_config : config, share, attribs);
}

EGLBoolean egl14_choose_config(EGLDisplay display, const EGLint *attribs, EGLConfig *configs, EGLint size, EGLint *count)
{
	REAL(eglChooseConfig);
	constexpr EGLint recordable_android = 0x3142;
	std::vector<EGLint> list;
	for (; attribs && *attribs != EGL_NONE; attribs += 2)
		if (attribs[0] != EGL_SURFACE_TYPE && attribs[0] != recordable_android)
			list.insert(list.end(), {attribs[0], attribs[1]});
	list.insert(list.end(), {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE});
	return real_eglChooseConfig(display, list.data(), configs, size, count);
}

EGLSurface egl14_create_window_surface(EGLDisplay display, EGLConfig config, EGLNativeWindowType window, const EGLint *attribs)
{
	return egl_impl::create_window_pbuffer(display, config, (ANativeWindow *)window, attribs);
}
