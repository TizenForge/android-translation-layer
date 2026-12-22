#include <android_view_InputChannel.h>
#include <input/InputTransport.h>
#undef LOG

#include "backend_state.h"

namespace {

template <typename... Args> void call_dispatcher(JNIEnv *env, const char *name, const char *sig, Args... args)
{
	jclass cls = find_class(env, "com/android/server/input/AtlInputDispatcher");
	env->CallStaticVoidMethod(cls, env->GetStaticMethodID(cls, name, sig), args...);
	check_uncaught(env, name);
}

template <typename... Args> void publish(JNIEnv *env, jobject channel, const char *name, android::status_t (android::InputPublisher::*send)(uint32_t, int32_t, Args...), Args... args)
{
	std::shared_ptr<android::InputChannel> input_channel = android::android_view_InputChannel_getInputChannel(env, channel);
	if (!input_channel)
		return;
	// The sender of the window does not know this sequence number, so it ignores the answer.
	static uint32_t seq = 0x80000000;
	android::InputPublisher publisher(input_channel);
	if (android::status_t status = (publisher.*send)(seq++ | 0x80000000, android::InputEvent::nextId(), args...); status != android::OK)
		LOG("input: no %s event: %d", name, status);
}

}

void dispatch_input_key(int device_id, int source, int code, int scan_code, bool pressed, int repeat, int meta, int flags, int64_t down_ms, int64_t event_ms)
{
	call_dispatcher(jni(), "nativeKey", "(IIIIZIIIJJ)V", device_id, source, code, scan_code, (jboolean)pressed, repeat, meta, flags, (jlong)down_ms, (jlong)event_ms);
}

void dispatch_input_motion(int device_id, int source, int action, int meta, int buttons, int64_t event_ms, const std::vector<int> &axes, const std::vector<float> &values)
{
	JNIEnv *env = jni();
	jintArray axis_array = env->NewIntArray(axes.size());
	env->SetIntArrayRegion(axis_array, 0, axes.size(), axes.data());
	jfloatArray value_array = env->NewFloatArray(values.size());
	env->SetFloatArrayRegion(value_array, 0, values.size(), values.data());
	call_dispatcher(env, "nativeMotion", "(IIIIIJ[I[F)V", device_id, source, action, meta, buttons, (jlong)event_ms, axis_array, value_array);
	env->DeleteLocalRef(axis_array);
	env->DeleteLocalRef(value_array);
}

void on_key(void *, int code, int pressed) { input_replay_key(code, pressed); }

void on_touch(void *, int action, int x, int y) { call_dispatcher(jni(), "nativeTouch", "(III)V", action, x, y); }

extern "C" void atltv_log_views() { call_static_void(jni(), "android/atl/ViewLog", "logTree", "()V"); }

EXPORT void Java_com_android_server_input_AtlInputDispatcher_nativeSendFocusEvent(JNIEnv *env, jclass, jobject channel, jboolean has_focus, jboolean in_touch_mode)
{
	publish(env, channel, "focus", &android::InputPublisher::publishFocusEvent, bool(has_focus), bool(in_touch_mode));
}

EXPORT void Java_com_android_server_input_AtlInputDispatcher_nativeSendCaptureEvent(JNIEnv *env, jclass, jobject channel, jboolean enabled)
{
	publish(env, channel, "capture", &android::InputPublisher::publishCaptureEvent, bool(enabled));
}

// No native object belongs to these handles.
EXPORT void Java_android_view_InputApplicationHandle_nativeDispose(JNIEnv *, jobject) {}
EXPORT void Java_android_view_InputWindowHandle_nativeDispose(JNIEnv *, jobject) {}
