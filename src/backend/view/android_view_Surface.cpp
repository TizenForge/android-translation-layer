#include <android/graphics/canvas.h>

#include "backend.h"
#include "compat/parcel.h"
#include "surface/hardware_buffer.h"
#include <utils/StrongPointer.h>

#include <android_runtime/android_view_Surface.h>

#include "surface/window.h"
#include "hwui/host.h"

using namespace surface;

static void throw_new(JNIEnv *env, const char *cls, const char *message) { env->ThrowNew(find_class(env, cls), message); }

static ANativeWindow *window_field(JNIEnv *env, jobject surface)
{
	static jfieldID lock_field = env->GetFieldID(find_class(env, "android/view/Surface"), "mLock", "Ljava/lang/Object;");
	jobject monitor = env->GetObjectField(surface, lock_field);
	env->MonitorEnter(monitor);
	auto *window = ptr<ANativeWindow>(long_field(env, surface, "mNativeObject"));
	if (window)
		ANativeWindow_acquire(window);
	env->MonitorExit(monitor);
	env->DeleteLocalRef(monitor);
	return window;
}

EXPORT ANativeWindow *ANativeWindow_fromSurface(JNIEnv *env, jobject surface) { return surface ? window_field(env, surface) : nullptr; }

namespace atl {

ANativeWindow *window_of_surface(JNIEnv *env, jobject surface) { return surface ? window_field(env, surface) : nullptr; }

}

namespace android {

sp<ANativeWindow> android_view_Surface_getNativeWindow(JNIEnv *env, jobject surface)
{
	ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
	sp<ANativeWindow> result = window;
	if (window)
		ANativeWindow_release(window);
	return result;
}

}

namespace surface {

jobject new_java_surface(JNIEnv *env, ANativeWindow *window)
{
	jclass cls = find_class(env, "android/view/Surface");
	static jmethodID constructor = env->GetMethodID(cls, "<init>", "(J)V");
	return env->NewObject(cls, constructor, handle(window));
}

bool lock_canvas(JNIEnv *env, ANativeWindow *window, jobject canvas_object, ARect *dirty, int *error)
{
	if (!ACanvas_isSupportedPixelFormat(ANativeWindow_getFormat(window)))
		ANativeWindow_setBuffersGeometry(window, 0, 0, WINDOW_FORMAT_RGBA_8888);
	ANativeWindow_Buffer buffer;
	if (*error = ANativeWindow_lock(window, &buffer, dirty); *error < 0)
		return false;
	android::graphics::Canvas canvas(env, canvas_object);
	canvas.setBuffer(&buffer, ANativeWindow_getBuffersDataSpace(window));
	if (dirty)
		canvas.clipRect(*dirty);
	return true;
}

void unlock_canvas(JNIEnv *env, ANativeWindow *window, jobject canvas_object)
{
	android::graphics::Canvas canvas(env, canvas_object);
	canvas.setBuffer(nullptr, 0);
	ANativeWindow_unlockAndPost(window);
}

}

EXPORT jobject ANativeWindow_toSurface(JNIEnv *env, ANativeWindow *window)
{
	ANativeWindow_acquire(window);
	return new_java_surface(env, window);
}

#define SURFACE(ret, name) EXPORT ret Java_android_view_Surface_##name

SURFACE(jlong, nativeCreateFromSurfaceTexture)(JNIEnv *env, jclass, jobject texture)
{
	auto *queue = ptr<BufferQueue>(long_field(env, texture, "mProducer"));
	if (!queue) {
		throw_new(env, "java/lang/IllegalArgumentException", "SurfaceTexture has already been released");
		return 0;
	}
	return handle(new_window(sk_ref_sp(queue)));
}

SURFACE(jlong, nativeCreateFromSurfaceControl)(JNIEnv *, jclass, jlong layer)
{
	std::lock_guard guard(surface::lock);
	return handle(new_window(sk_ref_sp(ptr<Layer>(layer)->buffers())));
}

SURFACE(jlong, nativeGetFromSurfaceControl)(JNIEnv *, jclass, jlong window, jlong layer)
{
	std::lock_guard guard(surface::lock);
	BufferQueue *queue = ptr<Layer>(layer)->buffers();
	return queue_of(ptr<ANativeWindow>(window)).get() == queue ? window : handle(new_window(sk_ref_sp(queue)));
}

SURFACE(void, nativeRelease)(JNIEnv *, jclass, jlong window) { ANativeWindow_release(ptr<ANativeWindow>(window)); }

SURFACE(jboolean, nativeIsValid)(JNIEnv *, jclass, jlong window) { return window != 0; }

SURFACE(jlong, nativeLockCanvas)(JNIEnv *env, jclass, jlong value, jobject canvas, jobject dirty_object)
{
	auto *window = ptr<ANativeWindow>(value);
	if (!window) {
		throw_new(env, "java/lang/IllegalArgumentException", nullptr);
		return 0;
	}
	static const char *const sides[] = {"left", "top", "right", "bottom"};
	ARect dirty{};
	int32_t *const values[] = {&dirty.left, &dirty.top, &dirty.right, &dirty.bottom};
	for (int i = 0; dirty_object && i < 4; i++)
		*values[i] = int_field(env, dirty_object, sides[i]);
	int error = 0;
	if (!lock_canvas(env, window, canvas, dirty_object ? &dirty : nullptr, &error)) {
		throw_new(env, error == -12 ? "android/view/Surface$OutOfResourcesException" : "java/lang/IllegalArgumentException", nullptr);
		return 0;
	}
	for (int i = 0; dirty_object && i < 4; i++)
		env->SetIntField(dirty_object, env->GetFieldID(find_class(env, "android/graphics/Rect"), sides[i], "I"), *values[i]);
	ANativeWindow_acquire(window);
	return value;
}

SURFACE(void, nativeUnlockCanvasAndPost)(JNIEnv *env, jclass, jlong window, jobject canvas)
{
	if (window)
		unlock_canvas(env, ptr<ANativeWindow>(window), canvas);
}

SURFACE(jint, nativeGetWidth)(JNIEnv *, jclass, jlong window) { return ANativeWindow_getWidth(ptr<ANativeWindow>(window)); }
SURFACE(jint, nativeGetHeight)(JNIEnv *, jclass, jlong window) { return ANativeWindow_getHeight(ptr<ANativeWindow>(window)); }

SURFACE(jlong, nativeGetNextFrameNumber)(JNIEnv *, jclass, jlong window)
{
	std::lock_guard guard(surface::lock);
	return jlong(queue_of(ptr<ANativeWindow>(window))->frame + 1);
}

SURFACE(void, nativeWriteToParcel)(JNIEnv *env, jclass, jlong window, jobject parcel)
{
	parcel_write_ref(env, parcel, window ? queue_of(ptr<ANativeWindow>(window)) : nullptr);
}

SURFACE(jlong, nativeReadFromParcel)(JNIEnv *env, jclass, jlong window, jobject parcel)
{
	sk_sp<SkRefCnt> ref = parcel_read_ref(env, parcel);
	auto *queue = static_cast<BufferQueue *>(ref.get());
	if (!queue)
		return 0;
	if (window && queue_of(ptr<ANativeWindow>(window)).get() == queue)
		return window;
	return handle(new_window(sk_ref_sp(queue)));
}

SURFACE(jint, nativeAttachAndQueueBufferWithColorSpace)(JNIEnv *env, jclass, jlong window, jobject buffer, jint)
{
	HardwareBuffer *source = hardware_buffer_of(env, buffer);
	if (!source)
		return -22;
	queue_of(ptr<ANativeWindow>(window))->post(source->image());
	return 0;
}

SURFACE(jint, nativeSetFrameRate)(JNIEnv *, jclass, jlong window, jfloat rate, jint compatibility, jint strategy) { return ANativeWindow_setFrameRateWithChangeStrategy(ptr<ANativeWindow>(window), rate, compatibility, strategy); }

// The queue of the process has no other consumer, so there is nothing to tell it.
SURFACE(jboolean, nativeIsConsumerRunningBehind)(JNIEnv *, jclass, jlong) { return false; }
SURFACE(void, nativeAllocateBuffers)(JNIEnv *, jclass, jlong) {}
SURFACE(jint, nativeSetScalingMode)(JNIEnv *, jclass, jlong, jint) { return 0; }
SURFACE(jint, nativeForceScopedDisconnect)(JNIEnv *, jclass, jlong) { return 0; }
SURFACE(jint, nativeSetSharedBufferModeEnabled)(JNIEnv *, jclass, jlong, jboolean) { return 0; }
SURFACE(jint, nativeSetAutoRefreshEnabled)(JNIEnv *, jclass, jlong, jboolean) { return 0; }

#define TEXTURE_VIEW(ret, name) EXPORT ret Java_android_view_TextureView_##name

static jfieldID texture_view_window(JNIEnv *env)
{
	static jfieldID field = env->GetFieldID(find_class(env, "android/view/TextureView"), "mNativeWindow", "J");
	return field;
}

TEXTURE_VIEW(void, nCreateNativeWindow)(JNIEnv *env, jobject self, jobject texture)
{
	auto *queue = ptr<BufferQueue>(long_field(env, texture, "mProducer"));
	if (queue)
		env->SetLongField(self, texture_view_window(env), handle(new_window(sk_ref_sp(queue))));
}

TEXTURE_VIEW(void, nDestroyNativeWindow)(JNIEnv *env, jobject self)
{
	if (auto *window = ptr<ANativeWindow>(env->GetLongField(self, texture_view_window(env)))) {
		ANativeWindow_release(window);
		env->SetLongField(self, texture_view_window(env), 0);
	}
}

TEXTURE_VIEW(jboolean, nLockCanvas)(JNIEnv *env, jclass, jlong window, jobject canvas, jobject dirty_object)
{
	if (!window)
		return false;
	ARect dirty{0, 0, 0x3fff, 0x3fff};
	static jclass rect = find_class(env, "android/graphics/Rect");
	if (dirty_object)
		dirty = {int_field(env, dirty_object, "left"), int_field(env, dirty_object, "top"), int_field(env, dirty_object, "right"), int_field(env, dirty_object, "bottom")};
	int error = 0;
	if (!lock_canvas(env, ptr<ANativeWindow>(window), canvas, &dirty, &error))
		return false;
	static jmethodID set = env->GetMethodID(rect, "set", "(IIII)V");
	if (dirty_object)
		env->CallVoidMethod(dirty_object, set, dirty.left, dirty.top, dirty.right, dirty.bottom);
	return true;
}

TEXTURE_VIEW(void, nUnlockCanvasAndPost)(JNIEnv *env, jclass, jlong window, jobject canvas) { unlock_canvas(env, ptr<ANativeWindow>(window), canvas); }
