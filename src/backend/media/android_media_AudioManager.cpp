#include "backend.h"
#include <atomic>
#include <cmath>

EXPORT jint Java_android_media_AudioManager_native_1get_1primary_1output_1sampling_1rate(JNIEnv *, jclass)
{
	return atltv_audio_out_sample_rate();
}

EXPORT jint Java_android_media_AudioManager_native_1get_1primary_1output_1frame_1count(JNIEnv *, jclass)
{
	return atltv_audio_out_frames_per_buffer();
}

EXPORT void Java_android_media_AudioManager_native_1play_1sound_1effect(JNIEnv *, jclass, jint effect)
{
	atltv_sound_effect(effect);
}

EXPORT jintArray Java_android_media_AudioManager_native_1devices(JNIEnv *env, jclass)
{
	enum { max = 16 };
	int devices[3 * max];
	int count = atltv_audio_devices(devices, max);
	if (count < 0)
		return nullptr;
	jintArray array = env->NewIntArray(3 * count);
	if (array)
		env->SetIntArrayRegion(array, 0, 3 * count, devices);
	return array;
}

EXPORT jint Java_android_media_AudioManager_native_1playback_1type(JNIEnv *, jclass)
{
	return atltv_audio_playback_device_type();
}

static jclass manager_class;
static jmethodID on_devices_changed;

EXPORT jboolean Java_android_media_AudioManager_native_1watch_1devices(JNIEnv *env, jclass cls)
{
	if (!manager_class) {
		on_devices_changed = env->GetStaticMethodID(cls, "onDevicesChanged", "()V");
		manager_class = static_cast<jclass>(env->NewGlobalRef(cls));
	}
	return atltv_audio_watch_devices();
}

void audio_devices_changed(void)
{
	run_on_main([](JNIEnv *env) {
		if (!manager_class)
			return;
		env->CallStaticVoidMethod(manager_class, on_devices_changed);
		check_uncaught(env, "AudioManager.onDevicesChanged");
	});
}

static std::atomic<float> app_gain{1.f};

float app_volume_gain() { return app_gain.load(std::memory_order_relaxed); }

// The index is 0 to 100. The points are the default media volume curve of AOSP, in millibel.
EXPORT void Java_android_media_AudioManager_nativeSetStreamVolume(JNIEnv *, jobject, jint index)
{
	static const int curve[][2] = {{1, -5800}, {20, -4000}, {60, -1700}, {100, 0}};
	float gain = 0.f;
	if (index >= 100) {
		gain = 1.f;
	} else if (index > 0) {
		int i = 0;
		while (index > curve[i + 1][0])
			i++;
		float t = (float)(index - curve[i][0]) / (curve[i + 1][0] - curve[i][0]);
		float mb = curve[i][1] + t * (curve[i + 1][1] - curve[i][1]);
		gain = std::pow(10.f, mb / 2000.f);
	}
	app_gain.store(gain, std::memory_order_relaxed);
	LOG("audio: app volume %d, gain %.4f", index, gain);
}
