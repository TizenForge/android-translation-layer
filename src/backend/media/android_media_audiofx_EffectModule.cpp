#ifdef ATLTV_FFMPEG_DIR
extern "C" {
}
#endif
#include "media/audio_effects.h"

using namespace media_impl;

EXPORT void Java_android_media_audiofx_EffectModule_native_1update(JNIEnv *env, jclass, jint id, jint session, jfloatArray values)
{
	std::shared_ptr<EffectConfig> config;
	if (values) {
		config = std::make_shared<EffectConfig>();
		config->session = session;
		config->values.resize(env->GetArrayLength(values));
		env->GetFloatArrayRegion(values, 0, (jsize)config->values.size(), config->values.data());
	}
	std::lock_guard lock(effects_mutex);
	if (config) {
		config->version = ++effects_version;
		effects[id] = config;
	} else {
		effects.erase(id);
	}
}
