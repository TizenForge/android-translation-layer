#include "backend.h"

#include <string>

EXPORT void Java_android_app_Activity_nativeOpenURI(JNIEnv *env, jclass, jstring uri)
{
	if (!uri)
		return;
	const char *text = env->GetStringUTFChars(uri, nullptr);
	atltv_open_uri(text);
	env->ReleaseStringUTFChars(uri, text);
}

void home_requested(void)
{
	run_on_main([](JNIEnv *env) {
		jclass activity = find_class(env, "android/app/Activity");
		env->CallStaticVoidMethod(activity, env->GetStaticMethodID(activity, "onHomeRequested", "()V"));
		env->DeleteLocalRef(activity);
		check_uncaught(env, "Activity.onHomeRequested");
	});
}

void intent_received(const char *text)
{
	run_on_main([intent = std::string(text)](JNIEnv *env) {
		jclass activity = find_class(env, "android/app/Activity");
		jstring java = java_text(env, intent);
		env->CallStaticVoidMethod(activity, env->GetStaticMethodID(activity, "onIntentReceived", "(Ljava/lang/String;)V"), java);
		env->DeleteLocalRef(java);
		env->DeleteLocalRef(activity);
		check_uncaught(env, "Activity.onIntentReceived");
	});
}
