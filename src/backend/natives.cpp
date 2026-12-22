#include "natives.h"

#include <android/graphics/jni_runtime.h>
#include <android_runtime/AndroidRuntime.h>

#include <hwui/Canvas.h>
#include <nativehelper/JNIHelp.h>
#undef LOG

#include "backend_state.h"
#include "surface/hardware_buffer.h"

#define FOR_EACH_NATIVE_CLASS(X)                      \
	X(android_util_CharsetUtils)                      \
	X(android_net_LocalSocketImpl)                    \
	X(android_net_NetworkUtils)                       \
	X(android_os_FileObserver)                        \
	X(android_os_SystemClock)                         \
	X(android_content_AssetManager)                   \
	X(android_content_StringBlock)                    \
	X(android_content_XmlBlock)                       \
	X(android_content_res_ApkAssets)                  \
	X(android_text_AndroidCharacter)                  \
	X(android_view_KeyCharacterMap)                   \
	X(android_view_InputDevice)                       \
	X(android_os_Parcel)                              \
	X(android_database_CursorWindow)                  \
	X(android_database_SQLiteConnection)              \
	X(android_database_SQLiteDebug)                   \
	X(android_database_SQLiteGlobal)                  \
	X(android_os_MessageQueue)                        \
	X(android_os_Trace)                               \
	X(android_os_SharedMemory)                        \
	X(com_android_internal_util_VirtualRefBasePtr)    \
	X(android_view_InputChannel)                      \
	X(android_view_InputEventReceiver)                \
	X(android_view_InputEventSender)                  \
	X(android_view_InputQueue)                        \
	X(android_view_KeyEvent)                          \
	X(android_view_MotionEvent)                       \
	X(android_view_VelocityTracker)                   \
	X(android_animation_PropertyValuesHolder)         \
	X(android_opengl_classes)

int register_android_media_ToneGenerator(JNIEnv *env);
int register_android_os_Process(JNIEnv *env);

namespace android {

extern int register_android_app_NativeActivity(JNIEnv *env);
#define DECLARE(name) extern int register_##name(JNIEnv *env);
FOR_EACH_NATIVE_CLASS(DECLARE)

JNIEnv *AndroidRuntime::getJNIEnv() { return jni(); }

int AndroidRuntime::registerNativeMethods(JNIEnv *env, const char *class_name, const JNINativeMethod *methods, int count)
{
	return jniRegisterNativeMethods(env, class_name, methods, count);
}

// Android has framework-res.apk in /system/framework. In the class path its manifest would hide the manifest of the app.
std::string AtlFrameworkPath(const char *path)
{
	static const std::string name = "/framework-res.apk";
	if (!path)
		return {};
	if (std::string("/system/framework") + name != path)
		return path;
	static const std::string real = [] {
		std::string resources = system_property(jni(), "atl.framework.resources");
		if (!resources.empty())
			return resources;
		std::string classes = system_property(jni(), "java.class.path");
		std::string framework = classes.substr(0, classes.find(':'));
		return framework.substr(0, framework.rfind('/')) + name;
	}();
	return real;
}

}

#define FOR_EACH_GLES_CLASS(X) \
	X(android_opengl_jni_GLES10)   \
	X(android_opengl_jni_GLES10Ext) \
	X(android_opengl_jni_GLES11)   \
	X(android_opengl_jni_GLES11Ext) \
	X(android_opengl_jni_GLES20)   \
	X(android_opengl_jni_GLES30)   \
	X(android_opengl_jni_GLES31)   \
	X(android_opengl_jni_GLES31Ext) \
	X(android_opengl_jni_GLES32)   \
	X(android_opengl_jni_EGL14)    \
	X(android_opengl_jni_EGL15)    \
	X(android_opengl_jni_EGLExt)   \
	X(com_google_android_gles_jni_EGLImpl) \
	X(com_google_android_gles_jni_GLImpl)

#define DECLARE_GLES(name) extern int register_##name(JNIEnv *env);
FOR_EACH_GLES_CLASS(DECLARE_GLES)
extern void register_com_android_i18n_timezone_internal_Memory(JNIEnv *env);
extern void register_com_android_i18n_util_Log(JNIEnv *env);

void register_natives(JNIEnv *env)
{
	init_android_graphics();
	if (register_android_graphics_classes(env) < 0)
		LOG("cannot register the graphics classes");
#define REGISTER(name) android::register_##name(env);
	FOR_EACH_NATIVE_CLASS(REGISTER)
#define REGISTER_GLES(name) register_##name(env);
	FOR_EACH_GLES_CLASS(REGISTER_GLES)
	::register_android_media_ToneGenerator(env);
	::register_android_os_Process(env);
	register_com_android_i18n_timezone_internal_Memory(env);
	register_com_android_i18n_util_Log(env);
	register_hardware_buffer(env);
	// The class NativeActivity initializes Context, which opens the app for 400 ms, so the font thread starts before it.
	call_static_void(env, "android/atl/AtlFontLoader", "start", "()V");
	android::register_android_app_NativeActivity(env);
	check(env, "register_natives");
}

jobject new_java_canvas(JNIEnv *env, SkCanvas *canvas)
{
	jclass cls = find_class(env, "android/graphics/Canvas");
	return env->NewObject(cls, env->GetMethodID(cls, "<init>", "(J)V"), handle(android::Canvas::create_canvas(canvas)));
}
