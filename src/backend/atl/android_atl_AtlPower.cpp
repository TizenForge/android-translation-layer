#include "backend.h"

static jclass power_class;
static jmethodID on_display_changed;

EXPORT jboolean Java_android_atl_AtlPower_native_1run(JNIEnv *, jclass, jint action)
{
	return atltv_power(action);
}

EXPORT void Java_android_atl_AtlPower_native_1userActivity(JNIEnv *, jclass)
{
	atltv_user_activity();
}

EXPORT jboolean Java_android_atl_AtlPower_native_1watch(JNIEnv *env, jclass cls)
{
	if (!power_class) {
		on_display_changed = env->GetStaticMethodID(cls, "onDisplayChanged", "(Z)V");
		power_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	return atltv_watch_display();
}

EXPORT jboolean Java_android_atl_AtlPower_native_1raise(JNIEnv *, jclass)
{
	return atltv_raise();
}

void display_changed(bool on)
{
	run_on_main([on](JNIEnv *env) {
		if (!power_class)
			return;
		env->CallStaticVoidMethod(power_class, on_display_changed, static_cast<jboolean>(on));
		check_uncaught(env, "AtlPower.onDisplayChanged");
	});
}
