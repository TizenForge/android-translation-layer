#include "backend_state.h"

// ActivityTaskSupervisor gives the activity that has the focus and tells if an app task has an activity.
EXPORT void Java_android_app_ActivityThread_nativeSetWindows(JNIEnv *, jclass, jobject current, jboolean app_visible)
{
	backend.has_activity = current != nullptr;
	if (app_visible)
		backend.quit_at_us = -1;
	else if (!backend.instrumented && !backend.hidden)
		request_quit_when_idle();
}

void on_host_visibility(int visible)
{
	LOG("lifecycle: the window is %s", visible ? "visible" : "hidden");
	backend.hidden = !visible;
	run_on_main([visible](JNIEnv *env) {
		jclass supervisor = find_class(env, "android/app/ActivityTaskSupervisor");
		env->CallStaticVoidMethod(supervisor, env->GetStaticMethodID(supervisor, "onHostVisibility", "(Z)V"), visible ? JNI_TRUE : JNI_FALSE);
		check(env, "ActivityTaskSupervisor.onHostVisibility");
	});
}

void low_memory(int warning)
{
	run_on_main([warning](JNIEnv *env) {
		jclass thread = find_class(env, "android/app/ActivityThread");
		env->CallStaticVoidMethod(thread, env->GetStaticMethodID(thread, "onLowMemoryWarning", "(I)V"), warning);
		check(env, "ActivityThread.onLowMemoryWarning");
	});
}
