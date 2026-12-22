#pragma once

#include <functional>
#include <memory>

#include <jni.h>

#include <SkCanvas.h>
#include <SkBitmap.h>
#include <SkImage.h>
#include <SkMatrix.h>
#include <GrDirectContext.h>

struct ANativeWindow;

// The parts of the backend that the renderer needs.
namespace atl {

// hwui has no thread of its own here: the main thread owns the GL context, so it is the render thread too.
bool on_render_thread();
void wake_render_thread();
sk_sp<GrDirectContext> gr_context();

void request_composite();
void after_composite(std::function<void()> work);
// The compositor calls the function to draw the content of the window. An empty function removes the content.
void set_window_content(ANativeWindow *window, std::function<void(SkCanvas *)> draw);
// The last frame of the window, for PixelCopy.
sk_sp<SkImage> window_image(ANativeWindow *window);
// The picture of the video that the window shows, or null. The video plane gives no frames to the window.
sk_sp<SkImage> video_image(ANativeWindow *window, int width, int height);

// The memory of a HardwareBuffer, which a bitmap shares as long as it keeps the owner.
struct BufferPixels {
	sk_sp<SkRefCnt> owner;
	void *address = nullptr;
	size_t row_bytes = 0;
	SkImageInfo info;
};
bool buffer_pixels(JNIEnv *env, jobject hardware_buffer, BufferPixels *pixels);
// The HardwareBuffer of the owner, or a new one with a copy of the pixels.
sk_sp<SkRefCnt> hardware_buffer(sk_sp<SkRefCnt> owner, const SkBitmap &bitmap);
jobject java_hardware_buffer(JNIEnv *env, sk_sp<SkRefCnt> owner, const SkBitmap &bitmap);

struct TextureSource {
	virtual ~TextureSource() = default;
	// Gives the newest image and its transform, or null before the first one.
	virtual sk_sp<SkImage> image(SkMatrix *transform) = 0;
};

// The caller releases the window.
ANativeWindow *window_of_surface(JNIEnv *env, jobject surface);
std::shared_ptr<TextureSource> texture_source(JNIEnv *env, jobject surface_texture);

}
