#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <android/surface_texture_jni.h>

#include <algorithm>
#include <array>

#include <SkBitmap.h>

#include "backend.h"
#include <utils/StrongPointer.h>

#include "surface/window.h"
#include "hwui/host.h"

using namespace surface;

namespace {

constexpr int invalid_operation = -38, no_init = -19;

struct Consumer {
	sk_sp<BufferQueue> queue = sk_make_sp<BufferQueue>();
	bool attached = false;
	GLuint name = 0;
	EGLContext context = EGL_NO_CONTEXT;
	// A GL_TEXTURE_2D with the pixels; the external texture of the app is an EGLImage of it.
	GLuint store = 0;
	uint64_t consumed = 0;
	int64_t timestamp = 0;
	SkMatrix transform = SkMatrix::I();
};

struct Fields {
	jfieldID texture, producer;
	jmethodID post_event;
	jclass cls;
};

const Fields &fields(JNIEnv *env)
{
	static const Fields result = [env] {
		jclass cls = find_class(env, "android/graphics/SurfaceTexture");
		return Fields{env->GetFieldID(cls, "mSurfaceTexture", "J"), env->GetFieldID(cls, "mProducer", "J"), env->GetStaticMethodID(cls, "postEventFromNative", "(Ljava/lang/ref/WeakReference;)V"), cls};
	}();
	return result;
}

Consumer *texture_of(JNIEnv *env, jobject self) { return ptr<Consumer>(env->GetLongField(self, fields(env).texture)); }

void free_store(Consumer &t)
{
	if (t.store)
		glDeleteTextures(1, &t.store);
	t.store = 0;
}

void upload(Consumer &t, const sk_sp<SkImage> &image)
{
	static auto create_image = reinterpret_cast<PFNEGLCREATEIMAGEKHRPROC>(eglGetProcAddress("eglCreateImageKHR"));
	static auto destroy_image = reinterpret_cast<PFNEGLDESTROYIMAGEKHRPROC>(eglGetProcAddress("eglDestroyImageKHR"));
	static auto target_texture = reinterpret_cast<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>(eglGetProcAddress("glEGLImageTargetTexture2DOES"));
	if (!image || !create_image || !destroy_image || !target_texture)
		return;
	SkBitmap pixels;
	pixels.allocPixels(SkImageInfo::Make(image->width(), image->height(), kRGBA_8888_SkColorType, kPremul_SkAlphaType));
	if (!image->readPixels(nullptr, pixels.pixmap(), 0, 0))
		return;
	GLint bound = 0;
	glGetIntegerv(GL_TEXTURE_BINDING_2D, &bound);
	free_store(t);
	glGenTextures(1, &t.store);
	glBindTexture(GL_TEXTURE_2D, t.store);
	glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
	glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, image->width(), image->height(), 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels.getPixels());
	glBindTexture(GL_TEXTURE_2D, GLuint(bound));
	EGLDisplay display = eglGetCurrentDisplay();
	EGLImageKHR shared = create_image(display, eglGetCurrentContext(), EGL_GL_TEXTURE_2D_KHR, reinterpret_cast<EGLClientBuffer>(uintptr_t(t.store)), nullptr);
	glBindTexture(GL_TEXTURE_EXTERNAL_OES, t.name);
	if (shared == EGL_NO_IMAGE_KHR)
		return;
	target_texture(GL_TEXTURE_EXTERNAL_OES, shared);
	destroy_image(display, shared);
}

// The rows of a buffer go down and the texture coordinates go up.
SkMatrix texture_transform(int transform)
{
	SkMatrix matrix = SkMatrix::MakeAll(1, 0, 0, 0, -1, 1, 0, 0, 1);
	if (transform & ANATIVEWINDOW_TRANSFORM_MIRROR_HORIZONTAL)
		matrix.preConcat(SkMatrix::MakeAll(-1, 0, 1, 0, 1, 0, 0, 0, 1));
	if (transform & ANATIVEWINDOW_TRANSFORM_MIRROR_VERTICAL)
		matrix.preConcat(SkMatrix::MakeAll(1, 0, 0, 0, -1, 1, 0, 0, 1));
	if (transform & ANATIVEWINDOW_TRANSFORM_ROTATE_90)
		matrix.preConcat(SkMatrix::MakeAll(0, -1, 1, 1, 0, 0, 0, 0, 1));
	return matrix;
}

int update(Consumer &t)
{
	sk_sp<SkImage> image;
	{
		std::lock_guard guard(surface::lock);
		if (t.queue->abandoned)
			return no_init;
		EGLContext current = eglGetCurrentContext();
		if (!t.attached || current == EGL_NO_CONTEXT || (t.context != EGL_NO_CONTEXT && t.context != current))
			return invalid_operation;
		t.context = current;
		if (t.consumed == t.queue->frame) {
			glBindTexture(GL_TEXTURE_EXTERNAL_OES, t.name);
			return 0;
		}
		t.consumed = t.queue->frame;
		t.timestamp = t.queue->timestamp;
		t.transform = texture_transform(t.queue->transform);
		image = t.queue->image;
	}
	upload(t, image);
	return 0;
}

std::array<float, 16> transform(const Consumer &t)
{
	const SkMatrix &m = t.transform;
	return {m[0], m[3], 0, 0, m[1], m[4], 0, 0, 0, 0, 1, 0, m[2], m[5], 0, 1};
}

void throw_state(JNIEnv *env, int error, const char *what)
{
	if (error == invalid_operation)
		env->ThrowNew(find_class(env, "java/lang/IllegalStateException"), what);
	else if (error < 0)
		env->ThrowNew(find_class(env, "java/lang/RuntimeException"), "Error during updateTexImage (see logcat for details)");
}

}

#define TEXTURE(ret, name) EXPORT ret Java_android_graphics_SurfaceTexture_##name

TEXTURE(void, nativeInit)(JNIEnv *env, jobject self, jboolean detached, jint name, jboolean, jobject weak_self)
{
	const Fields &f = fields(env);
	auto *t = new Consumer;
	t->attached = !detached;
	t->name = GLuint(name);
	t->queue->on_frame = event_poster(env, f.cls, f.post_event, weak_self);
	t->queue->ref();
	env->SetLongField(self, f.texture, handle(t));
	env->SetLongField(self, f.producer, handle(t->queue.get()));
}

TEXTURE(void, nativeFinalize)(JNIEnv *env, jobject self)
{
	Consumer *t = texture_of(env, self);
	if (!t)
		return;
	std::lock_guard guard(surface::lock);
	t->queue->abandon();
	t->queue->unref();
	env->SetLongField(self, fields(env).texture, 0);
	env->SetLongField(self, fields(env).producer, 0);
	delete t;
}

TEXTURE(void, nativeSetDefaultBufferSize)(JNIEnv *env, jobject self, jint width, jint height)
{
	std::lock_guard guard(surface::lock);
	Consumer *t = texture_of(env, self);
	if (width <= 0 || height <= 0)
		return;
	t->queue->width = width;
	t->queue->height = height;
}

TEXTURE(void, nativeUpdateTexImage)(JNIEnv *env, jobject self) { throw_state(env, update(*texture_of(env, self)), "Unable to update texture contents (see logcat for details)"); }

TEXTURE(void, nativeReleaseTexImage)(JNIEnv *env, jobject self)
{
	Consumer *t = texture_of(env, self);
	std::lock_guard guard(surface::lock);
	int error = t->queue->abandoned ? no_init : 0;
	throw_state(env, error, "Unable to release texture contents (see logcat for details)");
}

TEXTURE(jint, nativeDetachFromGLContext)(JNIEnv *env, jobject self)
{
	Consumer *t = texture_of(env, self);
	std::lock_guard guard(surface::lock);
	if (t->queue->abandoned)
		return no_init;
	EGLContext current = eglGetCurrentContext();
	if (!t->attached || current == EGL_NO_CONTEXT || (t->context != EGL_NO_CONTEXT && t->context != current))
		return invalid_operation;
	glDeleteTextures(1, &t->name);
	free_store(*t);
	t->attached = false;
	t->context = EGL_NO_CONTEXT;
	return 0;
}

TEXTURE(jint, nativeAttachToGLContext)(JNIEnv *env, jobject self, jint name)
{
	Consumer *t = texture_of(env, self);
	sk_sp<SkImage> image;
	{
		std::lock_guard guard(surface::lock);
		if (t->queue->abandoned)
			return no_init;
		if (t->attached || eglGetCurrentContext() == EGL_NO_CONTEXT)
			return invalid_operation;
		t->attached = true;
		t->name = GLuint(name);
		t->context = eglGetCurrentContext();
		if (t->consumed)
			image = t->queue->image;
	}
	glBindTexture(GL_TEXTURE_EXTERNAL_OES, t->name);
	upload(*t, image);
	return 0;
}

TEXTURE(void, nativeGetTransformMatrix)(JNIEnv *env, jobject self, jfloatArray out) { env->SetFloatArrayRegion(out, 0, 16, transform(*texture_of(env, self)).data()); }

TEXTURE(jlong, nativeGetTimestamp)(JNIEnv *env, jobject self) { return texture_of(env, self)->timestamp; }
TEXTURE(void, nativeRelease)(JNIEnv *env, jobject self) { texture_of(env, self)->queue->abandon(); }
TEXTURE(jboolean, nativeIsReleased)(JNIEnv *env, jobject self) { return texture_of(env, self)->queue->abandoned; }

struct ASurfaceTexture {
	jobject object;
	Consumer &consumer() { return *texture_of(jni(), object); }
};

EXPORT ASurfaceTexture *ASurfaceTexture_fromSurfaceTexture(JNIEnv *env, jobject object)
{
	if (!object || !env->IsInstanceOf(object, fields(env).cls) || !texture_of(env, object))
		return nullptr;
	return new ASurfaceTexture{env->NewGlobalRef(object)};
}

EXPORT void ASurfaceTexture_release(ASurfaceTexture *t)
{
	jni()->DeleteGlobalRef(t->object);
	delete t;
}

EXPORT ANativeWindow *ASurfaceTexture_acquireANativeWindow(ASurfaceTexture *t) { return new_window(t->consumer().queue); }
EXPORT int ASurfaceTexture_attachToGLContext(ASurfaceTexture *t, uint32_t name) { return Java_android_graphics_SurfaceTexture_nativeAttachToGLContext(jni(), t->object, jint(name)); }
EXPORT int ASurfaceTexture_detachFromGLContext(ASurfaceTexture *t) { return Java_android_graphics_SurfaceTexture_nativeDetachFromGLContext(jni(), t->object); }
EXPORT int ASurfaceTexture_updateTexImage(ASurfaceTexture *t) { return update(t->consumer()); }
EXPORT void ASurfaceTexture_getTransformMatrix(ASurfaceTexture *t, float matrix[16]) { std::ranges::copy(transform(t->consumer()), matrix); }
EXPORT int64_t ASurfaceTexture_getTimestamp(ASurfaceTexture *t) { return t->consumer().timestamp; }

namespace android {

sp<ANativeWindow> SurfaceTexture_getNativeWindow(JNIEnv *env, jobject surface_texture)
{
	Consumer *t = texture_of(env, surface_texture);
	if (!t)
		return nullptr;
	ANativeWindow *window = new_window(t->queue);
	sp<ANativeWindow> result = window;
	ANativeWindow_release(window);
	return result;
}

}

namespace atl {

struct QueueSource : TextureSource {
	sk_sp<BufferQueue> queue;
	sk_sp<SkImage> image(SkMatrix *transform) override
	{
		std::lock_guard guard(surface::lock);
		*transform = texture_transform(queue->transform);
		return queue->image;
	}
};

std::shared_ptr<TextureSource> texture_source(JNIEnv *env, jobject surface_texture)
{
	Consumer *t = surface_texture ? texture_of(env, surface_texture) : nullptr;
	if (!t)
		return nullptr;
	auto source = std::make_shared<QueueSource>();
	source->queue = t->queue;
	return source;
}

}
