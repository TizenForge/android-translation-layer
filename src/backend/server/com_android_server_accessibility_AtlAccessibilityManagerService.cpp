#include "backend.h"

static jclass service_class;
static jmethodID on_voice_guide_changed;

EXPORT jboolean Java_com_android_server_accessibility_AtlAccessibilityManagerService_native_1watch_1voice_1guide(JNIEnv *env, jclass cls)
{
	if (!service_class) {
		on_voice_guide_changed = env->GetStaticMethodID(cls, "onVoiceGuideChanged", "()V");
		service_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	return atltv_watch_voice_guide();
}

void voice_guide_changed(void)
{
	run_on_main([](JNIEnv *env) {
		if (!service_class)
			return;
		env->CallStaticVoidMethod(service_class, on_voice_guide_changed);
		check_uncaught(env, "AtlAccessibilityManagerService.onVoiceGuideChanged");
	});
}
