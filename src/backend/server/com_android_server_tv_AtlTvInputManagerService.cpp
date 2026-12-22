#include "backend.h"

#include <algorithm>
#include <string>

static jclass service_class;
static jmethodID on_inputs_changed;

EXPORT jstring Java_com_android_server_tv_AtlTvInputManagerService_native_1list(JNIEnv *env, jclass)
{
	std::string text(4096, '\0');
	size_t length = atltv_tv_inputs(text.data(), text.size());
	text.resize(std::min(length, text.size() - 1));
	return java_text(env, text);
}

EXPORT jboolean Java_com_android_server_tv_AtlTvInputManagerService_native_1watch(JNIEnv *env, jclass cls)
{
	if (!service_class) {
		on_inputs_changed = env->GetStaticMethodID(cls, "onInputsChanged", "()V");
		service_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	return atltv_watch_inputs();
}

EXPORT jboolean Java_com_android_server_tv_AtlTvInputManagerService_native_1select(JNIEnv *, jclass, jint port)
{
	return atltv_select_input(port);
}

void inputs_changed(void)
{
	run_on_main([](JNIEnv *env) {
		if (!service_class)
			return;
		env->CallStaticVoidMethod(service_class, on_inputs_changed);
		check_uncaught(env, "AtlTvInputManagerService.onInputsChanged");
	});
}
