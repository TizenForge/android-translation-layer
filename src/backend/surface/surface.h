#pragma once

#include <android/native_window.h>
#include <jni.h>

#include <cstdint>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

#include <SkCanvas.h>
#include <SkImage.h>
#include <SkMatrix.h>
#include <SkRefCnt.h>

/* The part of SurfaceFlinger and of libgui that one process needs. A BufferQueue keeps only its newest frame:
   an image that a producer posted, or the function of the renderer that draws a window. A Layer is a node of the display tree. */

#pragma GCC visibility push(hidden)

namespace surface {

// Guards all queues, windows and layers. Recursive, because the release of a reference can free a layer.
extern std::recursive_mutex lock;

struct Layer;

struct BufferQueue : SkRefCnt {
	int width = 1, height = 1;
	int format = WINDOW_FORMAT_RGBA_8888;
	bool abandoned = false;
	// A video codec had this queue as its output.
	bool video = false;
	sk_sp<SkImage> image;
	std::function<void(SkCanvas *)> draw;
	uint64_t frame = 0;
	int64_t timestamp = 0;
	// The bits of ANativeWindowTransform that the newest frame has.
	int transform = 0;
	// Called without the lock on the thread that posted the frame.
	std::function<void()> on_frame;
	std::function<void(uint64_t)> on_frame_locked;
	Layer *layer = nullptr;

	void post(sk_sp<SkImage> image, int64_t timestamp = 0, int transform = 0);
	void set_draw(std::function<void(SkCanvas *)> draw);
	void abandon();

private:
	void queued(std::unique_lock<std::recursive_mutex> &guard);
};

enum class LayerKind { buffer, color, container };

struct Layer : SkRefCnt {
	explicit Layer(std::string name) : name(std::move(name)) {}
	~Layer() override;

	std::string name;
	LayerKind kind = LayerKind::buffer;
	Layer *parent = nullptr;
	std::vector<sk_sp<Layer>> children;
	// The layer whose order this layer has. It keeps the geometry of its parent.
	Layer *relative = nullptr;
	std::vector<Layer *> relatives;
	int z = 0;
	float x = 0, y = 0;
	float matrix[4] = {1, 0, 0, 1};
	float alpha = 1;
	float corner_radius = 0;
	bool hidden = false;
	// The composer ignores the alpha of the pixels.
	bool opaque = false;
	SkIRect crop = SkIRect::MakeEmpty();
	SkColor4f color{0, 0, 0, 1};
	sk_sp<BufferQueue> queue;

	void set_parent(Layer *value);
	void set_relative(Layer *value);
	BufferQueue *buffers();
	bool on_display() const;
};

using Operation = std::function<void()>;

struct Transaction {
	std::vector<Operation> operations;
	void apply();
};

extern sk_sp<Layer> display_root;

int64_t now_ns();
SkImageInfo format_info(int format, int width, int height);
size_t bytes_per_pixel(int format);
ANativeWindow *new_window(sk_sp<BufferQueue> queue);
sk_sp<BufferQueue> queue_of(ANativeWindow *window);
// True when the frames of the window go to the display, so a player or a GL renderer can take the plane of the host.
bool on_display(ANativeWindow *window);
void mark_video(ANativeWindow *window);
bool had_video(ANativeWindow *window);
bool is_opaque(const BufferQueue &queue);
jobject new_java_surface(JNIEnv *env, ANativeWindow *window);
// The newest frame. Main thread only when the renderer draws the window.
sk_sp<SkImage> image_of(BufferQueue &queue);
// Returns a function that calls a static method of a Java consumer with its weak reference. The frames can come from a native thread that the VM does not know.
// The last copy of the function deletes the reference, so a producer can be inside a copy when the consumer closes.
std::function<void()> event_poster(JNIEnv *env, jclass cls, jmethodID method, jobject weak_self);

bool composite_wanted();
// Draws the display tree. Returns false when no window had content yet.
bool composite(SkCanvas *canvas, int width, int height, bool video_below);
// For an app that draws the window of the host itself: runs only the work that waits for the composite.
void skip_composite();
// The windows that the compositor shows now, without the video.
sk_sp<SkImage> screenshot();

bool lock_canvas(JNIEnv *env, ANativeWindow *window, jobject canvas, ARect *dirty, int *error);
void unlock_canvas(JNIEnv *env, ANativeWindow *window, jobject canvas);

}

#pragma GCC visibility pop
