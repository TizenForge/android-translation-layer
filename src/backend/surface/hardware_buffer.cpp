#include "surface/hardware_buffer.h"

#include <android/graphics/canvas.h>
#include <SkPixmap.h>

#include "backend.h"
#include "compat/parcel.h"
#include "hwui/host.h"
#include "surface/surface.h"

using namespace surface;

static int pixel_size(int format)
{
	switch (format) {
	case 3:
		return 3;
	case 0x21:
		return 1;
	case 0x30:
		return 2;
	case 0x31:
	case 0x32:
	case 0x33:
		return 4;
	case 0x34:
		return 5;
	case 0x35:
		return 1;
	case 0x23:
		return 2;
	default:
		return int(bytes_per_pixel(format));
	}
}

HardwareBuffer::HardwareBuffer(int width, int height, int format, int layers, jlong usage)
    : width(width), height(height), format(format), layers(layers), usage(usage), stride(width), pixel(pixel_size(format)), pixels(size_t(width) * height * pixel * layers)
{
}

sk_sp<SkImage> HardwareBuffer::image() const
{
	if (!bytes_per_pixel(format))
		return nullptr;
	return SkImage::MakeRasterCopy(SkPixmap(format_info(format, width, height), pixels.data(), size_t(stride) * bytes_per_pixel(format)));
}

HardwareBuffer *hardware_buffer_of(JNIEnv *env, jobject buffer) { return buffer ? ptr<HardwareBuffer>(long_field(env, buffer, "mNativeObject")) : nullptr; }

jobject new_java_hardware_buffer(JNIEnv *env, sk_sp<HardwareBuffer> buffer)
{
	jclass cls = find_class(env, "android/hardware/HardwareBuffer");
	static jmethodID constructor = env->GetMethodID(cls, "<init>", "(J)V");
	return env->NewObject(cls, constructor, handle(buffer.release()));
}

namespace atl {

bool buffer_pixels(JNIEnv *env, jobject hardware_buffer, BufferPixels *pixels)
{
	HardwareBuffer *buffer = hardware_buffer_of(env, hardware_buffer);
	size_t pixel = buffer ? bytes_per_pixel(buffer->format) : 0;
	if (!pixel)
		return false;
	*pixels = {sk_ref_sp(buffer), buffer->pixels.data(), buffer->stride * pixel, format_info(buffer->format, buffer->width, buffer->height)};
	return true;
}

static int format_of(SkColorType type)
{
	switch (type) {
	case kRGB_565_SkColorType:
		return 4;
	case kRGBA_F16_SkColorType:
		return 22;
	default:
		return 1;
	}
}

sk_sp<SkRefCnt> hardware_buffer(sk_sp<SkRefCnt> owner, const SkBitmap &bitmap)
{
	if (owner)
		return owner;
	constexpr jlong gpu_sampled_image = 1 << 8;
	int format = format_of(bitmap.colorType());
	auto buffer = sk_make_sp<HardwareBuffer>(bitmap.width(), bitmap.height(), format, 1, gpu_sampled_image);
	SkImageInfo info = format_info(format, bitmap.width(), bitmap.height()).makeColorSpace(bitmap.refColorSpace());
	bitmap.readPixels(info, buffer->pixels.data(), buffer->stride * bytes_per_pixel(format), 0, 0);
	return buffer;
}

jobject java_hardware_buffer(JNIEnv *env, sk_sp<SkRefCnt> owner, const SkBitmap &bitmap)
{
	return new_java_hardware_buffer(env, sk_ref_sp(static_cast<HardwareBuffer *>(hardware_buffer(std::move(owner), bitmap).get())));
}

}

bool hardware_buffer_supported(int width, int height, int format, int layers, jlong usage)
{
	constexpr int blob = 0x21, max_size = 16384;
	constexpr jlong cube_map = 1 << 25, protected_content = 1 << 14;
	if (width <= 0 || height <= 0 || layers <= 0 || !pixel_size(format) || usage & protected_content)
		return false;
	if (format == blob ? height != 1 || layers != 1 : width > max_size || height > max_size)
		return false;
	return !(usage & cube_map) || (width == height && layers % 6 == 0);
}

#define BUFFER(ret, name) EXPORT ret Java_android_hardware_HardwareBuffer_##name

BUFFER(jlong, nCreateHardwareBuffer)(JNIEnv *, jclass, jint width, jint height, jint format, jint layers, jlong usage)
{
	return hardware_buffer_supported(width, height, format, layers, usage) ? handle(new HardwareBuffer(width, height, format, layers, usage)) : 0;
}

BUFFER(jboolean, nIsSupported)(JNIEnv *, jclass, jint width, jint height, jint format, jint layers, jlong usage) { return hardware_buffer_supported(width, height, format, layers, usage); }

BUFFER(jlong, nCreateFromGraphicBuffer)(JNIEnv *env, jclass, jobject graphic)
{
	auto *buffer = ptr<HardwareBuffer>(long_field(env, graphic, "mNativeObject"));
	buffer->ref();
	return handle(buffer);
}

static void release(HardwareBuffer *buffer) { buffer->unref(); }

BUFFER(jlong, nGetNativeFinalizer)(JNIEnv *, jclass) { return handle(reinterpret_cast<void *>(release)); }
BUFFER(void, nWriteHardwareBufferToParcel)(JNIEnv *env, jclass, jlong buffer, jobject parcel) { parcel_write_ref(env, parcel, sk_ref_sp(ptr<HardwareBuffer>(buffer))); }
BUFFER(jlong, nReadHardwareBufferFromParcel)(JNIEnv *env, jclass, jobject parcel) { return handle(static_cast<HardwareBuffer *>(parcel_read_ref(env, parcel).release())); }
BUFFER(jint, nGetWidth)(JNIEnv *, jclass, jlong buffer) { return ptr<HardwareBuffer>(buffer)->width; }
BUFFER(jint, nGetHeight)(JNIEnv *, jclass, jlong buffer) { return ptr<HardwareBuffer>(buffer)->height; }
BUFFER(jint, nGetFormat)(JNIEnv *, jclass, jlong buffer) { return ptr<HardwareBuffer>(buffer)->format; }
BUFFER(jint, nGetLayers)(JNIEnv *, jclass, jlong buffer) { return ptr<HardwareBuffer>(buffer)->layers; }
BUFFER(jlong, nGetUsage)(JNIEnv *, jclass, jlong buffer) { return ptr<HardwareBuffer>(buffer)->usage; }

static jlong estimate_size(jlong buffer) { return jlong(ptr<HardwareBuffer>(buffer)->pixels.size()); }

// ART calls a @CriticalNative method without JNIEnv and class, and only when it is registered.
void register_hardware_buffer(JNIEnv *env)
{
	const JNINativeMethod method = {"nEstimateSize", "(J)J", reinterpret_cast<void *>(estimate_size)};
	env->RegisterNatives(env->FindClass("android/hardware/HardwareBuffer"), &method, 1);
}

#define GRAPHIC(ret, name) EXPORT ret Java_android_graphics_GraphicBuffer_##name

GRAPHIC(jlong, nCreateGraphicBuffer)(JNIEnv *env, jclass cls, jint width, jint height, jint format, jint usage)
{
	return Java_android_hardware_HardwareBuffer_nCreateHardwareBuffer(env, cls, width, height, format, 1, usage);
}

GRAPHIC(void, nDestroyGraphicBuffer)(JNIEnv *, jclass, jlong buffer) { release(ptr<HardwareBuffer>(buffer)); }
GRAPHIC(void, nWriteGraphicBufferToParcel)(JNIEnv *env, jclass, jlong buffer, jobject parcel) { parcel_write_ref(env, parcel, sk_ref_sp(ptr<HardwareBuffer>(buffer))); }
GRAPHIC(jlong, nReadGraphicBufferFromParcel)(JNIEnv *env, jclass, jobject parcel) { return handle(static_cast<HardwareBuffer *>(parcel_read_ref(env, parcel).release())); }

GRAPHIC(jboolean, nLockCanvas)(JNIEnv *env, jclass, jlong value, jobject canvas_object, jobject dirty)
{
	auto *buffer = ptr<HardwareBuffer>(value);
	if (!ACanvas_isSupportedPixelFormat(buffer->format))
		return false;
	ANativeWindow_Buffer target{buffer->width, buffer->height, buffer->stride, buffer->format, buffer->pixels.data(), {}};
	android::graphics::Canvas canvas(env, canvas_object);
	canvas.setBuffer(&target, 0);
	ARect bounds{0, 0, buffer->width, buffer->height};
	if (dirty)
		bounds = {int_field(env, dirty, "left"), int_field(env, dirty, "top"), int_field(env, dirty, "right"), int_field(env, dirty, "bottom")};
	canvas.clipRect(bounds);
	return true;
}

GRAPHIC(jboolean, nUnlockCanvasAndPost)(JNIEnv *env, jclass, jlong, jobject canvas)
{
	android::graphics::Canvas(env, canvas).setBuffer(nullptr, 0);
	return true;
}

GRAPHIC(jobject, nCreateFromHardwareBuffer)(JNIEnv *env, jclass cls, jobject source)
{
	HardwareBuffer *buffer = hardware_buffer_of(env, source);
	if (!buffer)
		return nullptr;
	static jmethodID constructor = env->GetMethodID(cls, "<init>", "(IIIIJ)V");
	buffer->ref();
	return env->NewObject(cls, constructor, buffer->width, buffer->height, buffer->format, jint(buffer->usage), handle(buffer));
}
