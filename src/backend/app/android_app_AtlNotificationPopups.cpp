#include "backend_state.h"

static jclass popups_class;
static jmethodID on_event;

EXPORT jboolean Java_android_app_AtlNotificationPopups_native_1show(JNIEnv *env, jclass cls, jint number, jstring title, jstring text, jobjectArray buttons)
{
	if (backend.hidden || atltv_media_active()) {
		LOG("notification: no popup %d, %s", number, backend.hidden ? "the window is hidden" : "a player is open");
		return false;
	}
	if (!popups_class) {
		on_event = env->GetStaticMethodID(cls, "onEvent", "(II)V");
		popups_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	std::vector<std::string> texts;
	for (jsize i = 0; i < env->GetArrayLength(buttons); i++) {
		auto button = static_cast<jstring>(env->GetObjectArrayElement(buttons, i));
		texts.push_back(utf8_of(env, button));
		env->DeleteLocalRef(button);
	}
	std::vector<const char *> pointers;
	for (const std::string &button : texts)
		pointers.push_back(button.c_str());
	return atltv_notification_show(number, utf8_of(env, title).c_str(), utf8_of(env, text).c_str(), pointers.data(), static_cast<int>(pointers.size()));
}

EXPORT void Java_android_app_AtlNotificationPopups_native_1hide(JNIEnv *, jclass, jint number)
{
	atltv_notification_hide(number);
}

void notification_event(int number, int event)
{
	run_on_main([number, event](JNIEnv *env) {
		env->CallStaticVoidMethod(popups_class, on_event, number, event);
		check_uncaught(env, "AtlNotificationPopups.onEvent");
	});
}
