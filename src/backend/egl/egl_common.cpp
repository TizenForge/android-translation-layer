#include <GLES3/gl3.h>
#include <math.h>
#include <time.h>

#include <array>

#include "egl/egl_common.h"
#include <EGL/eglext.h>
#include "surface/vsync.h"
#include "surface/window.h"

namespace __attribute__((visibility("hidden"))) egl_impl {

struct WindowPbuffer {
	sk_sp<surface::BufferQueue> queue;
	int width, height, format;
	sk_sp<SkColorSpace> color_space;
	bool encode_srgb = false;
	int64_t due = 0;
	int64_t presentation_time = 0;
};

thread_local EGLint own_error = EGL_SUCCESS;

static std::mutex pbuffers_mutex;
static std::map<EGLSurface, WindowPbuffer> pbuffers;

static EGLConfig pbuffer_config(EGLDisplay display, EGLConfig config)
{
	REAL(eglGetConfigAttrib);
	REAL(eglChooseConfig);
	EGLint types = 0;
	real_eglGetConfigAttrib(display, config, EGL_SURFACE_TYPE, &types);
	if (types & EGL_PBUFFER_BIT)
		return config;
	std::vector<EGLint> attribs{EGL_SURFACE_TYPE, EGL_PBUFFER_BIT};
	for (EGLint name : {EGL_RED_SIZE, EGL_GREEN_SIZE, EGL_BLUE_SIZE, EGL_ALPHA_SIZE, EGL_DEPTH_SIZE, EGL_STENCIL_SIZE, EGL_RENDERABLE_TYPE}) {
		EGLint value = 0;
		real_eglGetConfigAttrib(display, config, name, &value);
		attribs.insert(attribs.end(), {name, value});
	}
	attribs.push_back(EGL_NONE);
	EGLConfig found = nullptr;
	EGLint count = 0;
	return real_eglChooseConfig(display, attribs.data(), &found, 1, &count) && count > 0 ? found : config;
}

EGLSurface create_window_pbuffer(EGLDisplay display, EGLConfig config, ANativeWindow *window, const EGLint *window_attribs)
{
	REAL(eglCreatePbufferSurface);
	WindowPbuffer pbuffer;
	{
		std::lock_guard lock(surface::lock);
		if (window->queue->abandoned) {
			own_error = EGL_BAD_ALLOC;
			return EGL_NO_SURFACE;
		}
		pbuffer.queue = window->queue;
		pbuffer.width = std::max(1, window->width ? window->width : window->queue->width);
		pbuffer.height = std::max(1, window->height ? window->height : window->queue->height);
		pbuffer.format = window->format ? window->format : window->queue->format;
	}
	EGLint encoding = 0;
	for (const EGLint *a = window_attribs; a && *a != EGL_NONE; a += 2) {
		if (*a != EGL_GL_COLORSPACE_KHR)
			continue;
		if (a[1] == EGL_GL_COLORSPACE_SRGB_KHR || a[1] == EGL_GL_COLORSPACE_DISPLAY_P3_EXT)
			encoding = EGL_GL_COLORSPACE_SRGB_KHR;
		if (a[1] == EGL_GL_COLORSPACE_DISPLAY_P3_EXT || a[1] == EGL_GL_COLORSPACE_DISPLAY_P3_PASSTHROUGH_EXT)
			pbuffer.color_space = SkColorSpace::MakeRGB(SkNamedTransferFn::kSRGB, SkNamedGamut::kDisplayP3);
	}
	EGLint attribs[] = {EGL_WIDTH, pbuffer.width, EGL_HEIGHT, pbuffer.height, encoding ? EGL_GL_COLORSPACE_KHR : EGL_NONE, encoding, EGL_NONE};
	config = pbuffer_config(display, config);
	EGLSurface surface = real_eglCreatePbufferSurface(display, config, attribs);
	if (surface == EGL_NO_SURFACE && encoding) {
		attribs[4] = EGL_NONE;
		pbuffer.encode_srgb = true;
		surface = real_eglCreatePbufferSurface(display, config, attribs);
	}
	LOG("EGL: window pbuffer %dx%d: %s", pbuffer.width, pbuffer.height, surface ? "ok" : "failed");
	if (surface != EGL_NO_SURFACE) {
		std::lock_guard lock(pbuffers_mutex);
		pbuffers[surface] = std::move(pbuffer);
	}
	return surface;
}

/* The driver has no sRGB pbuffer, so the pixels are linear. */
static void encode_srgb(std::vector<uint8_t> &pixels)
{
	static const auto table = [] {
		std::array<uint8_t, 256> t;
		for (int i = 0; i < 256; i++) {
			float linear = i / 255.0f;
			float encoded = linear <= 0.0031308f ? linear * 12.92f : 1.055f * powf(linear, 1 / 2.4f) - 0.055f;
			t[i] = uint8_t(lroundf(encoded * 255));
		}
		return t;
	}();
	for (size_t i = 0; i < pixels.size(); i += 4)
		for (size_t c = i; c < i + 3; c++)
			pixels[c] = table[pixels[c]];
}

void fill_alpha()
{
	auto version = reinterpret_cast<const char *>(glGetString(GL_VERSION));
	bool numbered = version && !strncmp(version, "OpenGL ES ", 10);
	bool es2 = numbered && version[10] >= '2', es3 = numbered && version[10] >= '3';
	GLenum target = es3 ? GL_DRAW_FRAMEBUFFER : GL_FRAMEBUFFER;
	GLint framebuffer = 0;
	GLboolean mask[4];
	GLfloat color[4];
	if (es2)
		glGetIntegerv(es3 ? GL_DRAW_FRAMEBUFFER_BINDING : GL_FRAMEBUFFER_BINDING, &framebuffer);
	glGetBooleanv(GL_COLOR_WRITEMASK, mask);
	glGetFloatv(GL_COLOR_CLEAR_VALUE, color);
	bool scissor = glIsEnabled(GL_SCISSOR_TEST), discard = es3 && glIsEnabled(GL_RASTERIZER_DISCARD);

	if (framebuffer)
		glBindFramebuffer(target, 0);
	if (scissor)
		glDisable(GL_SCISSOR_TEST);
	if (discard)
		glDisable(GL_RASTERIZER_DISCARD);
	glColorMask(GL_FALSE, GL_FALSE, GL_FALSE, GL_TRUE);
	glClearColor(0, 0, 0, 1);
	glClear(GL_COLOR_BUFFER_BIT);

	glClearColor(color[0], color[1], color[2], color[3]);
	glColorMask(mask[0], mask[1], mask[2], mask[3]);
	if (discard)
		glEnable(GL_RASTERIZER_DISCARD);
	if (scissor)
		glEnable(GL_SCISSOR_TEST);
	if (framebuffer)
		glBindFramebuffer(target, framebuffer);
}

static sk_sp<SkImage> read_back(const WindowPbuffer &pbuffer)
{
	const int width = pbuffer.width, height = pbuffer.height, format = pbuffer.format;
	auto version = reinterpret_cast<const char *>(glGetString(GL_VERSION));
	bool es3 = version && !strncmp(version, "OpenGL ES ", 10) && version[10] >= '3';
	GLenum target = es3 ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER;
	GLint framebuffer = 0, pack_buffer = 0;
	glGetIntegerv(es3 ? GL_READ_FRAMEBUFFER_BINDING : GL_FRAMEBUFFER_BINDING, &framebuffer);
	if (framebuffer)
		glBindFramebuffer(target, 0);
	if (es3)
		glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING, &pack_buffer);
	if (pack_buffer)
		glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
	size_t row = size_t(width) * 4;
	std::vector<uint8_t> bottom_up(row * height);
	glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, bottom_up.data());
	if (pack_buffer)
		glBindBuffer(GL_PIXEL_PACK_BUFFER, pack_buffer);
	if (framebuffer)
		glBindFramebuffer(target, framebuffer);

	if (pbuffer.encode_srgb)
		encode_srgb(bottom_up);

	bool opaque = format == WINDOW_FORMAT_RGBX_8888 || format == WINDOW_FORMAT_RGB_565;
	auto info = surface::format_info(opaque ? WINDOW_FORMAT_RGBX_8888 : WINDOW_FORMAT_RGBA_8888, width, height);
	if (pbuffer.color_space)
		info = info.makeColorSpace(pbuffer.color_space);
	auto pixels = SkData::MakeUninitialized(bottom_up.size());
	for (int y = 0; y < height; y++)
		memcpy(static_cast<uint8_t *>(pixels->writable_data()) + row * y, bottom_up.data() + row * (height - 1 - y), row);
	return SkImage::MakeRasterData(info, std::move(pixels), row);
}

bool swap_window_pbuffer(EGLSurface surface, EGLBoolean *result)
{
	WindowPbuffer pbuffer;
	int64_t wait = 0;
	{
		std::lock_guard lock(pbuffers_mutex);
		auto it = pbuffers.find(surface);
		if (it == pbuffers.end())
			return false;
		// A real queue blocks the producer. This one lets it be one frame ahead of the display.
		int64_t now = surface::now_ns();
		it->second.due = std::max(now, it->second.due + surface::frame_interval_ns);
		wait = it->second.due - now - surface::frame_interval_ns;
		pbuffer = it->second;
		it->second.presentation_time = 0;
	}
	{
		std::lock_guard lock(surface::lock);
		if (pbuffer.queue->abandoned) {
			own_error = EGL_BAD_SURFACE;
			*result = EGL_FALSE;
			return true;
		}
	}
	if (surface::is_opaque(*pbuffer.queue))
		fill_alpha();
	pbuffer.queue->post(read_back(pbuffer), pbuffer.presentation_time);
	if (wait > 0) {
		timespec time{0, long(wait)};
		nanosleep(&time, nullptr);
	}
	*result = EGL_TRUE;
	return true;
}

bool set_presentation_time(EGLSurface surface, int64_t time)
{
	std::lock_guard lock(pbuffers_mutex);
	auto it = pbuffers.find(surface);
	if (it == pbuffers.end())
		return false;
	it->second.presentation_time = time;
	return true;
}

void forget_window_pbuffer(EGLSurface surface)
{
	std::lock_guard lock(pbuffers_mutex);
	pbuffers.erase(surface);
}

}
