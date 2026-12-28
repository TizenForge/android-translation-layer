#include <algorithm>
#include <cstring>
#include <ctime>
#include <memory>

#include <SkBitmap.h>
#include <SkPixmap.h>

#include "backend.h"
#include <system/window.h>
#include "hwui/host.h"

using namespace surface;

namespace surface {

std::recursive_mutex lock;

int64_t now_ns()
{
	timespec time;
	clock_gettime(CLOCK_MONOTONIC, &time);
	return time.tv_sec * 1000000000ll + time.tv_nsec;
}

void BufferQueue::queued(std::unique_lock<std::recursive_mutex> &guard)
{
	frame++;
	auto notify = on_frame;
	if (on_frame_locked)
		on_frame_locked(frame);
	bool shown = layer;
	guard.unlock();
	if (notify)
		notify();
	if (shown)
		atl::request_composite();
}

void BufferQueue::post(sk_sp<SkImage> value, int64_t when, int buffer_transform)
{
	std::unique_lock guard(lock);
	image = std::move(value);
	draw = nullptr;
	timestamp = when ? when : now_ns();
	transform = buffer_transform;
	queued(guard);
}

void BufferQueue::set_draw(std::function<void(SkCanvas *)> value)
{
	std::unique_lock guard(lock);
	if (!value) {
		draw = nullptr;
		return;
	}
	draw = std::move(value);
	image = nullptr;
	timestamp = now_ns();
	queued(guard);
}

template <typename Call> static void with_env(Call call)
{
	JNIEnv *env = nullptr;
	bool attached = java_vm()->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK;
	if (attached && java_vm()->AttachCurrentThread(&env, nullptr) != JNI_OK)
		return;
	call(env);
	if (attached)
		java_vm()->DetachCurrentThread();
}

std::function<void()> event_poster(JNIEnv *env, jclass cls, jmethodID method, jobject weak_self)
{
	std::shared_ptr<_jobject> weak(env->NewGlobalRef(weak_self), [](jobject object) {
		with_env([object](JNIEnv *env) { env->DeleteGlobalRef(object); });
	});
	return [cls, method, weak] {
		with_env([&](JNIEnv *env) { env->CallStaticVoidMethod(cls, method, weak.get()); });
	};
}

void BufferQueue::abandon()
{
	std::lock_guard guard(lock);
	abandoned = true;
	on_frame = nullptr;
	on_frame_locked = nullptr;
}

size_t bytes_per_pixel(int format)
{
	switch (format) {
	case 1:
	case 2:
	case 5:
	case 43:
		return 4;
	case 4:
		return 2;
	case 22:
		return 8;
	default:
		return 0;
	}
}

SkImageInfo format_info(int format, int width, int height)
{
	switch (format) {
	case 2:
		return SkImageInfo::Make(width, height, kRGB_888x_SkColorType, kOpaque_SkAlphaType);
	case 4:
		return SkImageInfo::Make(width, height, kRGB_565_SkColorType, kOpaque_SkAlphaType);
	case 5:
		return SkImageInfo::Make(width, height, kBGRA_8888_SkColorType, kPremul_SkAlphaType);
	case 22:
		return SkImageInfo::Make(width, height, kRGBA_F16_SkColorType, kPremul_SkAlphaType);
	case 43:
		return SkImageInfo::Make(width, height, kRGBA_1010102_SkColorType, kPremul_SkAlphaType);
	default:
		return SkImageInfo::Make(width, height, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
	}
}

ANativeWindow *new_window(sk_sp<BufferQueue> queue)
{
	auto *window = new ANativeWindow;
	window->queue = std::move(queue);
	return window;
}

sk_sp<BufferQueue> queue_of(ANativeWindow *window) { return window ? window->queue : nullptr; }

bool on_display(ANativeWindow *window)
{
	std::lock_guard guard(lock);
	return window && window->queue->layer && window->queue->layer->on_display();
}

void mark_video(ANativeWindow *window)
{
	std::lock_guard guard(lock);
	window->queue->video = true;
}

bool had_video(ANativeWindow *window)
{
	std::lock_guard guard(lock);
	return window->queue->video;
}

bool is_opaque(const BufferQueue &queue)
{
	std::lock_guard guard(lock);
	return queue.layer && queue.layer->opaque;
}

}

enum { no_init = -19, bad_value = -22, invalid_operation = -38, format_yv12 = 0x32315659 };

static size_t align16(size_t n) { return (n + 15) & ~size_t(15); }

// As the BT.601 limited range conversion of the Android composer.
static sk_sp<SkImage> yv12_image(const uint8_t *pixels, int width, int height)
{
	size_t stride = align16(width), chroma_stride = align16(stride / 2);
	const uint8_t *v_plane = pixels + stride * height, *u_plane = v_plane + chroma_stride * ((height + 1) / 2);
	SkBitmap bitmap;
	bitmap.allocPixels(SkImageInfo::Make(width, height, kRGBA_8888_SkColorType, kOpaque_SkAlphaType));
	auto clamp = [](int value) { return uint32_t(std::clamp(value >> 8, 0, 255)); };
	for (int y = 0; y < height; y++) {
		uint32_t *row = bitmap.getAddr32(0, y);
		for (int x = 0; x < width; x++) {
			int c = 298 * (pixels[y * stride + x] - 16) + 128;
			int d = u_plane[(y / 2) * chroma_stride + x / 2] - 128;
			int e = v_plane[(y / 2) * chroma_stride + x / 2] - 128;
			row[x] = clamp(c + 409 * e) | clamp(c - 100 * d - 208 * e) << 8 | clamp(c + 516 * d) << 16 | 0xff000000u;
		}
	}
	bitmap.setImmutable();
	return bitmap.asImage();
}

EXPORT void ANativeWindow_acquire(ANativeWindow *window) { window->ref(); }

EXPORT void ANativeWindow_release(ANativeWindow *window)
{
	std::lock_guard guard(surface::lock);
	window->unref();
}

int ANativeWindow::query(const ANativeWindow *window, int what, int *value) const
{
	*value = what == NATIVE_WINDOW_WIDTH ? ANativeWindow_getWidth(const_cast<ANativeWindow *>(window)) : ANativeWindow_getHeight(const_cast<ANativeWindow *>(window));
	return 0;
}

EXPORT int32_t ANativeWindow_getWidth(ANativeWindow *window)
{
	std::lock_guard guard(surface::lock);
	return window->queue->abandoned ? no_init : window->queue->width;
}

EXPORT int32_t ANativeWindow_getHeight(ANativeWindow *window)
{
	std::lock_guard guard(surface::lock);
	return window->queue->abandoned ? no_init : window->queue->height;
}

EXPORT int32_t ANativeWindow_getFormat(ANativeWindow *window)
{
	std::lock_guard guard(surface::lock);
	if (window->format)
		return window->format;
	return window->queue->abandoned ? no_init : window->queue->format;
}

EXPORT int32_t ANativeWindow_setBuffersGeometry(ANativeWindow *window, int32_t width, int32_t height, int32_t format)
{
	if (width < 0 || height < 0 || !width != !height)
		return bad_value;
	std::lock_guard guard(surface::lock);
	window->width = width;
	window->height = height;
	window->format = format;
	return 0;
}

EXPORT int32_t ANativeWindow_setBuffersTransform(ANativeWindow *window, int32_t transform)
{
	if (transform & ~7)
		return bad_value;
	window->transform = transform;
	return 0;
}

EXPORT int32_t ANativeWindow_setBuffersDataSpace(ANativeWindow *window, int32_t data_space)
{
	constexpr int32_t srgb = 142671872;
	if (!window || (data_space && data_space != srgb))
		return bad_value;
	window->data_space = data_space;
	return 0;
}

EXPORT int32_t ANativeWindow_getBuffersDataSpace(ANativeWindow *window) { return window ? window->data_space : bad_value; }
// The display has one refresh rate, so the functions only check the arguments.
EXPORT int32_t ANativeWindow_setFrameRateWithChangeStrategy(ANativeWindow *, float rate, int8_t compatibility, int8_t)
{
	bool valid = std::isfinite(rate) && rate >= 0 && (compatibility == ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_DEFAULT || compatibility == ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
	return valid ? 0 : -EINVAL;
}

EXPORT int32_t ANativeWindow_setFrameRate(ANativeWindow *window, float rate, int8_t compatibility) { return ANativeWindow_setFrameRateWithChangeStrategy(window, rate, compatibility, ANATIVEWINDOW_CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS); }
EXPORT void ANativeWindow_tryAllocateBuffers(ANativeWindow *) {}

EXPORT int32_t ANativeWindow_lock(ANativeWindow *window, ANativeWindow_Buffer *out, ARect *dirty)
{
	std::lock_guard guard(surface::lock);
	if (window->locked)
		return invalid_operation;
	if (window->queue->abandoned)
		return no_init;
	int width = window->width ? window->width : std::max(window->queue->width, 1);
	int height = window->height ? window->height : std::max(window->queue->height, 1);
	int format = window->format ? window->format : window->queue->format;
	int stride = width;
	size_t size;
	if (format == format_yv12) {
		stride = int(align16(width));
		size = size_t(stride) * height + 2 * align16(stride / 2) * ((height + 1) / 2);
	} else if (size_t pixel = bytes_per_pixel(format)) {
		size = size_t(width) * height * pixel;
	} else {
		return bad_value;
	}
	// The pixels stay after a post, so a new lock of the same geometry starts with the last frame.
	const ANativeWindow_Buffer &last = window->buffer;
	bool same = last.bits && last.width == width && last.height == height && last.format == format;
	if (!same)
		window->pixels.assign(size, 0);
	if (dirty) {
		SkIRect bounds = SkIRect::MakeWH(width, height), wanted = SkIRect::MakeLTRB(dirty->left, dirty->top, dirty->right, dirty->bottom);
		if (!same)
			wanted = bounds;
		else if (!wanted.intersect(bounds))
			wanted = SkIRect::MakeEmpty();
		*dirty = {wanted.fLeft, wanted.fTop, wanted.fRight, wanted.fBottom};
	}
	window->locked = true;
	window->buffer = {width, height, stride, format, window->pixels.data(), {}};
	*out = window->buffer;
	return 0;
}

EXPORT int32_t ANativeWindow_unlockAndPost(ANativeWindow *window)
{
	sk_sp<SkImage> image;
	sk_sp<BufferQueue> queue;
	int transform;
	{
		std::lock_guard guard(surface::lock);
		if (!window->locked)
			return invalid_operation;
		window->locked = false;
		if (window->queue->abandoned)
			return no_init;
		const ANativeWindow_Buffer &buffer = window->buffer;
		image = buffer.format == format_yv12 ? yv12_image(window->pixels.data(), buffer.width, buffer.height)
		                                     : SkImage::MakeRasterCopy(SkPixmap(format_info(buffer.format, buffer.width, buffer.height), window->pixels.data(), size_t(buffer.width) * bytes_per_pixel(buffer.format)));
		queue = window->queue;
		transform = window->transform;
	}
	queue->post(std::move(image), 0, transform);
	return 0;
}
