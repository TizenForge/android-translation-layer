#include <algorithm>
#include <deque>

#include "backend.h"
#include "hwui/host.h"
#include "surface/hardware_buffer.h"
#include "surface/surface.h"

using namespace surface;

namespace {

enum { acquire_success, acquire_no_buffers, acquire_max_images };

constexpr int format_private = 0x22;

struct Frame {
	sk_sp<HardwareBuffer> buffer;
	int64_t timestamp;
};

struct Reader : SkRefCnt {
	sk_sp<BufferQueue> queue = sk_make_sp<BufferQueue>();
	int max_images;
	jlong usage;
	int acquired = 0;
	std::deque<Frame> pending;
};

struct Fields {
	jclass cls;
	jfieldID context, buffer, timestamp;
	jmethodID post_event;
};

const Fields &fields(JNIEnv *env)
{
	static const Fields result = [env] {
		jclass cls = find_class(env, "android/media/ImageReader"), image = find_class(env, "android/media/ImageReader$SurfaceImage");
		return Fields{cls, env->GetFieldID(cls, "mNativeContext", "J"), env->GetFieldID(image, "mNativeBuffer", "J"), env->GetFieldID(image, "mTimestamp", "J"), env->GetStaticMethodID(cls, "postEventFromNative", "(Ljava/lang/Object;)V")};
	}();
	return result;
}

Reader *reader_of(JNIEnv *env, jobject self) { return ptr<Reader>(env->GetLongField(self, fields(env).context)); }
HardwareBuffer *buffer_of(JNIEnv *env, jobject image) { return ptr<HardwareBuffer>(env->GetLongField(image, fields(env).buffer)); }

// A producer waits for a free buffer on Android. Here the oldest frame goes, so that the main thread never waits for itself.
void take_frame(Reader &reader)
{
	sk_sp<SkImage> image = image_of(*reader.queue);
	if (!image)
		return;
	int format = reader.queue->format;
	auto buffer = sk_make_sp<HardwareBuffer>(image->width(), image->height(), format, 1, reader.usage);
	if (!image->readPixels(atl::gr_context().get(), format_info(format, image->width(), image->height()), buffer->pixels.data(), buffer->stride * bytes_per_pixel(format), 0, 0))
		return;
	std::lock_guard guard(surface::lock);
	reader.pending.push_back({std::move(buffer), reader.queue->timestamp});
	if (int(reader.pending.size()) > reader.max_images + 1)
		reader.pending.pop_front();
}

jobjectArray planes(JNIEnv *env, int count, const char *class_name, const char *signature, jobject outer, HardwareBuffer &buffer)
{
	jclass cls = env->FindClass(class_name);
	jobjectArray result = env->NewObjectArray(count, cls, nullptr);
	if (!result || !count)
		return result;
	int pixel = int(bytes_per_pixel(buffer.format));
	jobject bytes = env->NewDirectByteBuffer(buffer.pixels.data(), jlong(buffer.pixels.size()));
	jmethodID constructor = env->GetMethodID(cls, "<init>", signature);
	jobject plane = outer ? env->NewObject(cls, constructor, outer, buffer.stride * pixel, pixel, bytes) : env->NewObject(cls, constructor, buffer.stride * pixel, pixel, bytes);
	env->SetObjectArrayElement(result, 0, plane);
	return result;
}

}

#define READER(ret, name) EXPORT ret Java_android_media_ImageReader_##name
#define IMAGE(ret, name) EXPORT ret Java_android_media_ImageReader_00024SurfaceImage_##name

READER(void, nativeClassInit)(JNIEnv *, jclass) {}

READER(void, nativeInit)(JNIEnv *env, jobject self, jobject weak_self, jint width, jint height, jint format, jint max_images, jlong usage)
{
	if (format != format_private && !bytes_per_pixel(format)) {
		env->ThrowNew(find_class(env, "java/lang/UnsupportedOperationException"), "The image format is not supported");
		return;
	}
	const Fields &f = fields(env);
	auto reader = sk_make_sp<Reader>();
	reader->max_images = max_images;
	reader->usage = usage;
	reader->queue->width = width;
	reader->queue->height = height;
	reader->queue->format = format == format_private ? WINDOW_FORMAT_RGBA_8888 : format;
	reader->queue->on_frame = [reader = reader.get(), post = event_poster(env, f.cls, f.post_event, weak_self)] {
		sk_sp<Reader> keep = sk_ref_sp(reader);
		take_frame(*keep);
		post();
	};
	env->SetLongField(self, f.context, handle(reader.release()));
}

READER(void, nativeClose)(JNIEnv *env, jobject self)
{
	Reader *reader = reader_of(env, self);
	if (!reader)
		return;
	std::lock_guard guard(surface::lock);
	env->SetLongField(self, fields(env).context, 0);
	reader->queue->abandon();
	reader->pending.clear();
	reader->unref();
}

READER(jobject, nativeGetSurface)(JNIEnv *env, jobject self) { return new_java_surface(env, new_window(reader_of(env, self)->queue)); }

READER(jint, nativeImageSetup)(JNIEnv *env, jobject self, jobject image)
{
	Reader *reader = reader_of(env, self);
	const Fields &f = fields(env);
	std::lock_guard guard(surface::lock);
	if (reader->acquired >= reader->max_images)
		return acquire_max_images;
	if (reader->pending.empty())
		return acquire_no_buffers;
	Frame frame = std::move(reader->pending.front());
	reader->pending.pop_front();
	reader->acquired++;
	env->SetLongField(image, f.buffer, handle(frame.buffer.release()));
	env->SetLongField(image, f.timestamp, frame.timestamp);
	return acquire_success;
}

READER(void, nativeReleaseImage)(JNIEnv *env, jobject self, jobject image)
{
	HardwareBuffer *buffer = buffer_of(env, image);
	if (!buffer)
		return;
	env->SetLongField(image, fields(env).buffer, 0);
	buffer->unref();
	std::lock_guard guard(surface::lock);
	if (Reader *reader = reader_of(env, self))
		reader->acquired = std::max(reader->acquired - 1, 0);
}

READER(jint, nativeDetachImage)(JNIEnv *env, jobject self, jobject)
{
	std::lock_guard guard(surface::lock);
	Reader *reader = reader_of(env, self);
	reader->acquired = std::max(reader->acquired - 1, 0);
	return 0;
}

READER(void, nativeDiscardFreeBuffers)(JNIEnv *, jobject) {}

READER(jobjectArray, nativeCreateImagePlanes)(JNIEnv *env, jclass, jint count, jobject graphic, jint, jint, jint, jint, jint, jint)
{
	return planes(env, count, "android/media/ImageReader$ImagePlane", "(IILjava/nio/ByteBuffer;)V", nullptr, *ptr<HardwareBuffer>(long_field(env, graphic, "mNativeObject")));
}

READER(void, nativeUnlockGraphicBuffer)(JNIEnv *, jclass, jobject) {}

IMAGE(jobjectArray, nativeCreatePlanes)(JNIEnv *env, jobject self, jint count, jint, jlong)
{
	return planes(env, count, "android/media/ImageReader$SurfaceImage$SurfacePlane", "(Landroid/media/ImageReader$SurfaceImage;IILjava/nio/ByteBuffer;)V", self, *buffer_of(env, self));
}

IMAGE(jint, nativeGetWidth)(JNIEnv *env, jobject self) { return buffer_of(env, self)->width; }
IMAGE(jint, nativeGetHeight)(JNIEnv *env, jobject self) { return buffer_of(env, self)->height; }
IMAGE(jint, nativeGetFormat)(JNIEnv *env, jobject self, jint) { return buffer_of(env, self)->format; }
IMAGE(jint, nativeGetFenceFd)(JNIEnv *, jobject) { return -1; }
IMAGE(jobject, nativeGetHardwareBuffer)(JNIEnv *env, jobject self) { return new_java_hardware_buffer(env, sk_ref_sp(buffer_of(env, self))); }
