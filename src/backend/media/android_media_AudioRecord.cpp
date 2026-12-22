#include <mutex>
#include <shared_mutex>
#include <vector>

#include "backend.h"

namespace {

constexpr int encoding_pcm_8bit = 3;

struct Recorder {
	atltv_audio_in *in;
	int channels;
	// A read holds it shared while it blocks, so release takes it only after the stop ended the read.
	std::shared_mutex life;
};

Recorder *recorder(jlong handle) { return reinterpret_cast<Recorder *>(handle); }

// Reads at most the requested samples as 16-bit PCM. Gives the read samples or a negative AudioRecord error.
int read_samples(Recorder *r, std::vector<int16_t> &pcm, int samples)
{
	std::shared_lock lock(r->life);
	if (!r->in)
		return -3;
	pcm.resize(samples);
	int bytes = atltv_audio_in_read(r->in, pcm.data(), (unsigned)samples * 2);
	return bytes < 0 ? -1 : bytes / 2;
}

} // namespace

EXPORT jint Java_android_media_AudioRecord_native_1min_1buffer_1size(JNIEnv *, jclass, jint rate, jint channels)
{
	return atltv_audio_in_buffer_size(rate, channels);
}

EXPORT jlong Java_android_media_AudioRecord_native_1open(JNIEnv *, jclass, jint rate, jint channels)
{
	atltv_audio_in *in = atltv_audio_in_open(rate, channels);
	return in ? reinterpret_cast<jlong>(new Recorder{in, channels, {}}) : 0;
}

EXPORT jint Java_android_media_AudioRecord_native_1record(JNIEnv *, jclass, jlong handle, jboolean record)
{
	// A stop must not wait for the lock, because it ends the read that holds it.
	return atltv_audio_in_record(recorder(handle)->in, record);
}

EXPORT void Java_android_media_AudioRecord_native_1release(JNIEnv *, jclass, jlong handle)
{
	Recorder *r = recorder(handle);
	atltv_audio_in_record(r->in, false);
	{
		std::unique_lock lock(r->life);
		atltv_audio_in_close(r->in);
		r->in = nullptr;
	}
	delete r;
}

EXPORT jint Java_android_media_AudioRecord_native_1read_1shorts(JNIEnv *env, jclass, jlong handle, jshortArray data, jint offset, jint samples)
{
	std::vector<int16_t> pcm;
	int read = read_samples(recorder(handle), pcm, samples);
	if (read > 0)
		env->SetShortArrayRegion(data, offset, read, pcm.data());
	return read;
}

EXPORT jint Java_android_media_AudioRecord_native_1read_1bytes(JNIEnv *env, jclass, jlong handle, jbyteArray data, jint offset, jint bytes, jint encoding)
{
	std::vector<int16_t> pcm;
	if (encoding == encoding_pcm_8bit) {
		int read = read_samples(recorder(handle), pcm, bytes);
		if (read <= 0)
			return read;
		std::vector<jbyte> out(read);
		for (int i = 0; i < read; i++)
			out[i] = (jbyte)((pcm[i] >> 8) + 128);
		env->SetByteArrayRegion(data, offset, read, out.data());
		return read;
	}
	int read = read_samples(recorder(handle), pcm, bytes / 2);
	if (read > 0)
		env->SetByteArrayRegion(data, offset, read * 2, reinterpret_cast<const jbyte *>(pcm.data()));
	return read < 0 ? read : read * 2;
}

EXPORT jint Java_android_media_AudioRecord_native_1read_1floats(JNIEnv *env, jclass, jlong handle, jfloatArray data, jint offset, jint samples)
{
	std::vector<int16_t> pcm;
	int read = read_samples(recorder(handle), pcm, samples);
	if (read <= 0)
		return read;
	std::vector<float> out(read);
	for (int i = 0; i < read; i++)
		out[i] = pcm[i] / 32768.f;
	env->SetFloatArrayRegion(data, offset, read, out.data());
	return read;
}
