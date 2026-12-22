#include "backend.h"

static jclass storages_class;
static jmethodID on_storages_changed;

EXPORT jboolean Java_android_atl_AtlStorages_native_1watch(JNIEnv *env, jclass cls)
{
	if (!storages_class) {
		on_storages_changed = env->GetStaticMethodID(cls, "onStoragesChanged", "()V");
		storages_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	return atltv_watch_storages();
}

void storages_changed(void)
{
	run_on_main([](JNIEnv *env) {
		if (!storages_class)
			return;
		env->CallStaticVoidMethod(storages_class, on_storages_changed);
		check_uncaught(env, "AtlStorages.onStoragesChanged");
	});
}
