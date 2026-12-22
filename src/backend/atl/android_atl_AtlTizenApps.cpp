#include "backend.h"

#include <algorithm>
#include <string>

static jclass apps_class;
static jmethodID on_apps_changed;
static jmethodID on_message;

EXPORT jstring Java_android_atl_AtlTizenApps_native_1list(JNIEnv *env, jclass, jboolean launcher)
{
	std::string text(32768, '\0');
	size_t length = atltv_installed_apps(launcher, text.data(), text.size());
	if (length >= text.size()) {
		text.resize(length + 1);
		length = atltv_installed_apps(launcher, text.data(), text.size());
	}
	text.resize(std::min(length, text.size() - 1));
	return java_text(env, text);
}

EXPORT jstring Java_android_atl_AtlTizenApps_native_1signer(JNIEnv *env, jclass, jstring id)
{
	const char *id_text = env->GetStringUTFChars(id, nullptr);
	std::string text(4096, '\0');
	size_t length = atltv_app_signer(id_text, text.data(), text.size());
	if (length >= text.size()) {
		text.resize(length + 1);
		length = atltv_app_signer(id_text, text.data(), text.size());
	}
	env->ReleaseStringUTFChars(id, id_text);
	text.resize(std::min(length, text.size() - 1));
	return java_text(env, text);
}

EXPORT jstring Java_android_atl_AtlTizenApps_native_1home(JNIEnv *env, jclass)
{
	std::string text(1024, '\0');
	size_t length = atltv_home_app(text.data(), text.size());
	text.resize(std::min(length, text.size() - 1));
	return java_text(env, text);
}

EXPORT jboolean Java_android_atl_AtlTizenApps_native_1watch(JNIEnv *env, jclass cls)
{
	if (!apps_class) {
		on_apps_changed = env->GetStaticMethodID(cls, "onAppsChanged", "()V");
		on_message = env->GetStaticMethodID(cls, "onMessage", "(Ljava/lang/String;)V");
		apps_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	return atltv_watch_apps();
}

EXPORT void Java_android_atl_AtlTizenApps_native_1launch(JNIEnv *env, jclass, jstring id)
{
	const char *text = env->GetStringUTFChars(id, nullptr);
	atltv_launch_app(text);
	env->ReleaseStringUTFChars(id, text);
}

EXPORT jboolean Java_android_atl_AtlTizenApps_native_1open_1home_1page(JNIEnv *, jclass)
{
	return atltv_open_home_page();
}

EXPORT void Java_android_atl_AtlTizenApps_native_1select_1home(JNIEnv *, jclass, jboolean own)
{
	atltv_select_home(own);
}

EXPORT jboolean Java_android_atl_AtlTizenApps_native_1start(JNIEnv *env, jclass, jstring id, jstring intent)
{
	const char *id_text = env->GetStringUTFChars(id, nullptr);
	const char *intent_text = env->GetStringUTFChars(intent, nullptr);
	bool started = atltv_start_activity(id_text, intent_text);
	env->ReleaseStringUTFChars(intent, intent_text);
	env->ReleaseStringUTFChars(id, id_text);
	return started;
}

EXPORT jboolean Java_android_atl_AtlTizenApps_native_1restart(JNIEnv *env, jclass, jstring intent)
{
	const char *text = intent ? env->GetStringUTFChars(intent, nullptr) : nullptr;
	bool set = atltv_restart(text);
	if (text)
		env->ReleaseStringUTFChars(intent, text);
	return set;
}

void apps_changed(void)
{
	run_on_main([](JNIEnv *env) {
		if (!apps_class)
			return;
		env->CallStaticVoidMethod(apps_class, on_apps_changed);
		check_uncaught(env, "AtlTizenApps.onAppsChanged");
	});
}

void message_shown(const char *text)
{
	run_on_main([message = std::string(text)](JNIEnv *env) {
		if (!apps_class)
			return;
		jstring java = java_text(env, message);
		env->CallStaticVoidMethod(apps_class, on_message, java);
		env->DeleteLocalRef(java);
		check_uncaught(env, "AtlTizenApps.onMessage");
	});
}
