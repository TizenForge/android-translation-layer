#define EGL_EGLEXT_PROTOTYPES
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <dlfcn.h>
#include <unistd.h>

#include <condition_variable>

#include "egl/java_egl.h"
#include "egl/egl_common.h"
#include "hwui/host.h"
#include "surface/surface.h"

/* EGL for the bionic libraries. A window surface on the display is the window surface of the host: the
   main thread stops drawing and releases it, and the app thread draws and swaps it. */

namespace {

void *real_egl()
{
	static void *lib = [] {
		void *handle = dlopen("libEGL.so.1", RTLD_NOW | RTLD_NOLOAD);
		return handle ? handle : dlopen("libEGL.so.1", RTLD_NOW);
	}();
	return lib;
}

struct {
	EGLDisplay display = EGL_NO_DISPLAY;
	EGLSurface surface = EGL_NO_SURFACE;
	// The host context stays current with this surface while an app thread owns the window.
	EGLSurface spare = EGL_NO_SURFACE;
	EGLContext context = EGL_NO_CONTEXT;
	EGLConfig config = nullptr;
	std::mutex mutex;
	std::condition_variable changed;
	bool wanted = false;
	bool released = false;
	bool app_owned = false;
	sk_sp<surface::BufferQueue> queue;
	pid_t main_thread = 0;
} host_gl;

}

void *real_egl_symbol(const char *name) { return dlsym(real_egl(), name); }

void *native_gl_display() { return host_gl.display; }

void native_gl_init()
{
	REAL(eglGetCurrentDisplay);
	REAL(eglGetCurrentSurface);
	REAL(eglGetCurrentContext);
	REAL(eglQuerySurface);
	REAL(eglChooseConfig);
	REAL(eglCreatePbufferSurface);
	host_gl.main_thread = gettid();
	host_gl.display = real_eglGetCurrentDisplay();
	host_gl.surface = real_eglGetCurrentSurface(EGL_DRAW);
	host_gl.context = real_eglGetCurrentContext();
	EGLint id = 0, count = 0;
	real_eglQuerySurface(host_gl.display, host_gl.surface, EGL_CONFIG_ID, &id);
	EGLint attrs[] = {EGL_CONFIG_ID, id, EGL_NONE};
	real_eglChooseConfig(host_gl.display, attrs, &host_gl.config, 1, &count);
	EGLint size[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
	host_gl.spare = real_eglCreatePbufferSurface(host_gl.display, host_gl.config, size);
	LOG("EGL: host config %d (%d found)%s", id, count, host_gl.spare == EGL_NO_SURFACE ? ", no pbuffer" : "");
}

bool native_gl_active()
{
	std::lock_guard lock(host_gl.mutex);
	return host_gl.wanted || host_gl.released;
}

static bool host_window() { return host_gl.surface != EGL_NO_SURFACE; }

static void release_window()
{
	REAL(eglMakeCurrent);
	if (!real_eglMakeCurrent(host_gl.display, host_gl.spare, host_gl.spare, host_gl.context)) {
		LOG("EGL: the main thread has no GL context without its window");
		real_eglMakeCurrent(host_gl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
	}
	host_gl.released = true;
	host_gl.changed.notify_all();
}

/* Runs on the main thread in each loop iteration. Returns true while the app owns the window. */
bool native_gl_main_thread()
{
	REAL(eglMakeCurrent);
	std::lock_guard lock(host_gl.mutex);
	if (host_gl.wanted && !host_gl.released) {
		release_window();
	} else if (!host_gl.wanted && host_gl.released) {
		// It fails while the surface is still current on the app thread. The next iteration tries again.
		host_gl.released = !real_eglMakeCurrent(host_gl.display, host_gl.surface, host_gl.surface, host_gl.context);
		if (!host_gl.released && std::exchange(host_gl.app_owned, false))
			LOG("EGL: the main thread owns the window surface again");
	}
	return host_gl.released;
}

/* The app can block the main thread in a callback of its surface, so the window is free for the app thread before the
   callback. The calls can nest. */
void native_gl_lend(bool lend)
{
	static int depth;
	if (gettid() != host_gl.main_thread || !host_window())
		return;
	depth += lend ? 1 : -1;
	if (!depth) {
		native_gl_main_thread();
	} else if (std::lock_guard lock(host_gl.mutex); lend && depth == 1 && !host_gl.released) {
		release_window();
	}
}

void *native_gl_window_config() { return host_window() ? host_gl.config : nullptr; }

EXPORT EGLDisplay eglGetDisplay(EGLNativeDisplayType display)
{
	REAL(eglGetDisplay);
	return host_window() ? host_gl.display : real_eglGetDisplay(display);
}

EXPORT EGLDisplay eglGetPlatformDisplay(EGLenum platform, void *display, const EGLAttrib *attribs)
{
	REAL(eglGetPlatformDisplay);
	if (platform == EGL_PLATFORM_ANDROID_KHR)
		return eglGetDisplay((EGLNativeDisplayType)display);
	return real_eglGetPlatformDisplay ? real_eglGetPlatformDisplay(platform, display, attribs) : EGL_NO_DISPLAY;
}

EXPORT EGLBoolean eglTerminate(EGLDisplay display)
{
	REAL(eglTerminate);
	return host_window() ? EGL_TRUE : real_eglTerminate(display);
}

EXPORT EGLBoolean eglChooseConfig(EGLDisplay display, const EGLint *attrs, EGLConfig *configs, EGLint size, EGLint *count)
{
	if (!host_window())
		return pbuffer_window_choose_config(display, attrs, configs, size, count);
	*count = 1;
	if (configs && size > 0)
		configs[0] = host_gl.config;
	return EGL_TRUE;
}

EXPORT EGLSurface eglCreateWindowSurface(EGLDisplay display, EGLConfig config, EGLNativeWindowType window, const EGLint *attribs)
{
	auto target = (ANativeWindow *)window;
	egl_impl::own_error = EGL_SUCCESS;
	if (!target)
		return EGL_NO_SURFACE;
	// The main thread cannot release the host surface to itself.
	if (!host_window() || !surface::on_display(target) || gettid() == host_gl.main_thread)
		return egl_impl::create_window_pbuffer(display, config, target, attribs);
	std::unique_lock lock(host_gl.mutex);
	// An app can draw on two windows at a time, for example Cobalt clears its video window while it starts its
	// main window. The second window waits for the first, else it draws in a pbuffer. Cobalt also clears the window
	// after each video. The main window is not free then, and Cobalt stands still during the wait.
	const auto limit = std::chrono::seconds(surface::had_video(target) ? 0 : 1);
	if (!host_gl.changed.wait_for(lock, limit, [] { return !host_gl.wanted; })) {
		LOG("EGL: a second window surface, which draws in a pbuffer");
		lock.unlock();
		return egl_impl::create_window_pbuffer(display, config, target, attribs);
	}
	host_gl.wanted = true;
	atl::request_composite();
	if (!host_gl.changed.wait_for(lock, std::chrono::seconds(5), [] { return host_gl.released; })) {
		host_gl.wanted = false;
		host_gl.changed.notify_all();
		LOG("EGL: the main thread did not release the window surface");
		return EGL_NO_SURFACE;
	}
	host_gl.app_owned = true;
	host_gl.queue = surface::queue_of(target);
	LOG("EGL: the app thread owns the window surface");
	return host_gl.surface;
}

EXPORT EGLSurface eglCreatePlatformWindowSurface(EGLDisplay display, EGLConfig config, void *window, const EGLAttrib *attribs)
{
	std::vector<EGLint> list;
	for (; attribs && *attribs != EGL_NONE; attribs += 2)
		list.insert(list.end(), {(EGLint)attribs[0], (EGLint)attribs[1]});
	list.push_back(EGL_NONE);
	return eglCreateWindowSurface(display, config, (EGLNativeWindowType)window, list.data());
}

EXPORT EGLBoolean eglDestroySurface(EGLDisplay display, EGLSurface surface)
{
	if (!host_window() || surface != host_gl.surface) {
		REAL(eglDestroySurface);
		egl_impl::forget_window_pbuffer(surface);
		return real_eglDestroySurface(display, surface);
	}
	std::lock_guard lock(host_gl.mutex);
	host_gl.wanted = false;
	host_gl.queue = nullptr;
	host_gl.changed.notify_all();
	atl::request_composite();
	return EGL_TRUE;
}

#define FORWARD(ret, name, params, args) \
	EXPORT ret name params                \
	{                                     \
		REAL(name);                       \
		egl_impl::own_error = EGL_SUCCESS; \
		return real_##name args;          \
	}

EXPORT EGLint eglGetError()
{
	REAL(eglGetError);
	EGLint error = real_eglGetError();
	EGLint own = std::exchange(egl_impl::own_error, EGL_SUCCESS);
	return own != EGL_SUCCESS ? own : error;
}

FORWARD(EGLBoolean, eglInitialize, (EGLDisplay d, EGLint *major, EGLint *minor), (d, major, minor))
FORWARD(const char *, eglQueryString, (EGLDisplay d, EGLint name), (d, name))
FORWARD(EGLBoolean, eglGetConfigs, (EGLDisplay d, EGLConfig *c, EGLint size, EGLint *count), (d, c, size, count))
FORWARD(EGLBoolean, eglGetConfigAttrib, (EGLDisplay d, EGLConfig c, EGLint attr, EGLint *value), (d, c, attr, value))
FORWARD(EGLSurface, eglCreatePbufferSurface, (EGLDisplay d, EGLConfig c, const EGLint *attrs), (d, c, attrs))
FORWARD(EGLSurface, eglCreatePixmapSurface, (EGLDisplay d, EGLConfig c, EGLNativePixmapType p, const EGLint *attrs), (d, c, p, attrs))
FORWARD(EGLBoolean, eglQuerySurface, (EGLDisplay d, EGLSurface s, EGLint attr, EGLint *value), (d, s, attr, value))
FORWARD(EGLBoolean, eglBindAPI, (EGLenum api), (api))
FORWARD(EGLenum, eglQueryAPI, (), ())
FORWARD(EGLBoolean, eglWaitClient, (), ())
FORWARD(EGLBoolean, eglSurfaceAttrib, (EGLDisplay d, EGLSurface s, EGLint attr, EGLint value), (d, s, attr, value))
FORWARD(EGLBoolean, eglBindTexImage, (EGLDisplay d, EGLSurface s, EGLint buffer), (d, s, buffer))
FORWARD(EGLBoolean, eglReleaseTexImage, (EGLDisplay d, EGLSurface s, EGLint buffer), (d, s, buffer))
FORWARD(EGLBoolean, eglSwapInterval, (EGLDisplay d, EGLint interval), (d, interval))
FORWARD(EGLContext, eglCreateContext, (EGLDisplay d, EGLConfig c, EGLContext share, const EGLint *attrs), (d, c, share, attrs))
FORWARD(EGLBoolean, eglDestroyContext, (EGLDisplay d, EGLContext c), (d, c))

// The main thread waits for the window surface that the app destroyed while it was current.
static void wake_waiting_main_thread()
{
	if (std::lock_guard lock(host_gl.mutex); host_gl.released && !host_gl.wanted)
		atl::request_composite();
}

EXPORT EGLBoolean eglMakeCurrent(EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context)
{
	REAL(eglMakeCurrent);
	egl_impl::own_error = EGL_SUCCESS;
	EGLBoolean result = real_eglMakeCurrent(display, draw, read, context);
	wake_waiting_main_thread();
	return result;
}

EXPORT EGLBoolean eglReleaseThread()
{
	REAL(eglReleaseThread);
	egl_impl::own_error = EGL_SUCCESS;
	EGLBoolean result = real_eglReleaseThread();
	wake_waiting_main_thread();
	return result;
}

FORWARD(EGLContext, eglGetCurrentContext, (), ())
FORWARD(EGLSurface, eglGetCurrentSurface, (EGLint which), (which))
FORWARD(EGLDisplay, eglGetCurrentDisplay, (), ())
FORWARD(EGLBoolean, eglQueryContext, (EGLDisplay d, EGLContext c, EGLint attr, EGLint *value), (d, c, attr, value))
FORWARD(EGLBoolean, eglWaitGL, (), ())
FORWARD(EGLBoolean, eglWaitNative, (EGLint engine), (engine))
static std::atomic<int> swaps{0};

int native_gl_swaps() { return swaps; }

EXPORT EGLBoolean eglSwapBuffers(EGLDisplay display, EGLSurface surface)
{
	REAL(eglSwapBuffers);
	egl_impl::own_error = EGL_SUCCESS;
	if (EGLBoolean result; egl_impl::swap_window_pbuffer(surface, &result))
		return result;
	swaps++;
	if (surface == host_gl.surface) {
		std::unique_lock lock(host_gl.mutex);
		sk_sp<surface::BufferQueue> queue = host_gl.queue;
		lock.unlock();
		if (queue && surface::is_opaque(*queue))
			egl_impl::fill_alpha();
	}
	if (atltv_host *host = backend_host(); host && host->app_swap)
		host->app_swap(host->ctx, display, surface);
	return real_eglSwapBuffers(display, surface);
}

EXPORT EGLBoolean eglSwapBuffersWithDamageKHR(EGLDisplay display, EGLSurface surface, const EGLint *, EGLint)
{
	return eglSwapBuffers(display, surface);
}

EXPORT EGLBoolean eglPresentationTimeANDROID(EGLDisplay, EGLSurface surface, EGLnsecsANDROID time)
{
	egl_impl::own_error = EGL_SUCCESS;
	if (egl_impl::set_presentation_time(surface, time) || (host_window() && surface == host_gl.surface))
		return EGL_TRUE;
	egl_impl::own_error = EGL_BAD_SURFACE;
	return EGL_FALSE;
}

FORWARD(EGLBoolean, eglCopyBuffers, (EGLDisplay d, EGLSurface s, EGLNativePixmapType p), (d, s, p))

/* The app must get the functions of this file, which know the window surfaces. */
EXPORT __eglMustCastToProperFunctionPointerType eglGetProcAddress(const char *name)
{
	REAL(eglGetProcAddress);
	static const std::map<std::string_view, __eglMustCastToProperFunctionPointerType> own = {
#define OWN(name) {#name, (__eglMustCastToProperFunctionPointerType)name}
		OWN(eglGetDisplay), OWN(eglGetPlatformDisplay), OWN(eglTerminate), OWN(eglChooseConfig), OWN(eglCreateWindowSurface),
		OWN(eglCreatePlatformWindowSurface), OWN(eglDestroySurface), OWN(eglSwapBuffers), OWN(eglSwapBuffersWithDamageKHR), OWN(eglPresentationTimeANDROID),
		OWN(eglMakeCurrent), OWN(eglReleaseThread),
#undef OWN
	};
	auto found = own.find(name);
	return found != own.end() ? found->second : real_eglGetProcAddress(name);
}

#ifdef ATL_TV_EGL_FIRST
/* The bionic linker searches all the host libraries for an import, and on Tizen 3 libEGL of the TV comes before this file.
   The linker takes a function with this prefix first. */
#define PREFER(name) EXPORT decltype(name) bionic_##name __attribute__((alias(#name)));
PREFER(eglGetDisplay)
PREFER(eglGetPlatformDisplay)
PREFER(eglTerminate)
PREFER(eglChooseConfig)
PREFER(eglCreateWindowSurface)
PREFER(eglCreatePlatformWindowSurface)
PREFER(eglDestroySurface)
PREFER(eglSwapBuffers)
PREFER(eglSwapBuffersWithDamageKHR)
PREFER(eglPresentationTimeANDROID)
PREFER(eglMakeCurrent)
PREFER(eglReleaseThread)
PREFER(eglGetError)
PREFER(eglGetProcAddress)
#endif
