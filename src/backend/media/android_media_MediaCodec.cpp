#include <android/native_window_jni.h>

#include <cstring>

#include "backend.h"
#include "surface/surface.h"

namespace {

struct Bytes {
	const uint8_t *data;
	size_t size;
};

// The JNI argument keeps direct storage alive through synchronous codec submission.
Bytes bytes_of(JNIEnv *env, jobject buffer, std::vector<uint8_t> &scratch)
{
	if (!buffer)
		return {};
	jclass cls = find_class(env, "java/nio/ByteBuffer");
	static jmethodID position = env->GetMethodID(cls, "position", "()I");
	static jmethodID limit = env->GetMethodID(cls, "limit", "()I");
	static jmethodID has_array = env->GetMethodID(cls, "hasArray", "()Z");
	static jmethodID array = env->GetMethodID(cls, "array", "()[B");
	static jmethodID array_offset = env->GetMethodID(cls, "arrayOffset", "()I");
	int from = env->CallIntMethod(buffer, position), to = env->CallIntMethod(buffer, limit);
	if (from < 0 || to <= from)
		return {};
	size_t size = to - from;
	if (auto *direct = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer))) {
		if (to > env->GetDirectBufferCapacity(buffer))
			return {};
		return {direct + from, size};
	}
	if (env->CallBooleanMethod(buffer, has_array)) {
		scratch.resize(size);
		auto bytes = static_cast<jbyteArray>(env->CallObjectMethod(buffer, array));
		int offset = env->CallIntMethod(buffer, array_offset);
		env->GetByteArrayRegion(bytes, offset + from, (jsize)size, reinterpret_cast<jbyte *>(scratch.data()));
		env->DeleteLocalRef(bytes);
		return {scratch.data(), size};
	}
	return {};
}

atltv_codec *codec_of(jlong codec) { return ptr<atltv_codec>(codec); }

}

EXPORT jlong Java_android_media_MediaCodec_native_1constructor(JNIEnv *env, jobject, jstring name, jlong join, jboolean own)
{
	const char *chars = env->GetStringUTFChars(name, nullptr);
	atltv_codec *codec = atltv_codec_new(chars, codec_of(join), own);
	env->ReleaseStringUTFChars(name, chars);
	return handle(codec);
}

EXPORT void Java_android_media_MediaCodec_native_1set_1video_1format(JNIEnv *, jobject, jlong codec, jint width, jint height, jfloat fps)
{
	atltv_codec_set_video_format(codec_of(codec), width, height, fps);
}

EXPORT void Java_android_media_MediaCodec_native_1set_1video_1color(JNIEnv *env, jobject, jlong codec, jint standard, jint transfer, jint range, jobject info)
{
	std::vector<uint8_t> scratch;
	Bytes data = bytes_of(env, info, scratch);
	atltv_codec_set_video_color(codec_of(codec), standard, transfer, range, data.data, data.size);
}

EXPORT void Java_android_media_MediaCodec_native_1set_1hdr10_1plus(JNIEnv *env, jobject, jlong codec, jobject info)
{
	std::vector<uint8_t> scratch;
	Bytes data = bytes_of(env, info, scratch);
	atltv_codec_set_hdr10_plus(codec_of(codec), data.data, data.size);
}

EXPORT void Java_android_media_MediaCodec_native_1configure_1audio(JNIEnv *env, jobject, jlong codec, jobject csd0, jint sample_rate, jint channels)
{
	std::vector<uint8_t> scratch;
	Bytes csd = bytes_of(env, csd0, scratch);
	atltv_codec_configure_audio(codec_of(codec), csd.data, csd.size, sample_rate, channels);
}

EXPORT void Java_android_media_MediaCodec_native_1configure_1video(JNIEnv *env, jobject, jlong codec, jobject csd0, jobject csd1, jobject)
{
	std::vector<uint8_t> config, scratch;
	for (jobject buffer : {csd0, csd1}) {
		Bytes part = bytes_of(env, buffer, scratch);
		if (part.size)
			config.insert(config.end(), part.data, part.data + part.size);
	}
	atltv_codec_configure_video(codec_of(codec), config.data(), config.size());
}

EXPORT void Java_android_media_MediaCodec_native_1start(JNIEnv *, jobject, jlong) {}

EXPORT jint Java_android_media_MediaCodec_native_1queueInputBuffer(JNIEnv *env, jobject, jlong codec, jobject buffer, jlong pts_us)
{
	if (!buffer)
		return atltv_codec_queue(codec_of(codec), nullptr, 0, pts_us);
	std::vector<uint8_t> scratch;
	Bytes data = bytes_of(env, buffer, scratch);
	static const uint8_t empty = 0;
	return atltv_codec_queue(codec_of(codec), data.size ? data.data : &empty, data.size, pts_us);
}

EXPORT void Java_android_media_MediaCodec_native_1queue_1config(JNIEnv *env, jobject, jlong codec, jobject config)
{
	std::vector<uint8_t> scratch;
	Bytes data = bytes_of(env, config, scratch);
	atltv_codec_queue_config(codec_of(codec), data.data, data.size);
}

EXPORT void Java_android_media_MediaCodec_native_1set_1secure(JNIEnv *, jobject, jlong codec) { atltv_codec_set_secure(codec_of(codec)); }

EXPORT jint Java_android_media_MediaCodec_native_1queueSecureInputBuffer(JNIEnv *env, jobject, jlong codec, jobject buffer, jobject media_crypto, jint count, jbyteArray key, jbyteArray iv, jintArray clear, jintArray encrypted, jlong pts_us)
{
	std::vector<uint8_t> scratch;
	Bytes data = bytes_of(env, buffer, scratch);
	std::vector<int32_t> clear_sizes(count), encrypted_sizes(count);
	env->GetIntArrayRegion(clear, 0, count, clear_sizes.data());
	env->GetIntArrayRegion(encrypted, 0, count, encrypted_sizes.data());
	atltv_crypto crypto = {};
	crypto.session = (int32_t)long_field(env, media_crypto, "mNativeContext");
	crypto.count = count;
	env->GetByteArrayRegion(key, 0, sizeof crypto.key_id, reinterpret_cast<jbyte *>(crypto.key_id));
	env->GetByteArrayRegion(iv, 0, sizeof crypto.iv, reinterpret_cast<jbyte *>(crypto.iv));
	crypto.clear = clear_sizes.data();
	crypto.encrypted = encrypted_sizes.data();
	static const uint8_t empty = 0;
	return atltv_codec_queue_secure(codec_of(codec), data.size ? data.data : &empty, data.size, &crypto, pts_us);
}

// Gives 0 for an output, 1 for no output, or 2 for an output with a new picture size, which is then in the codec.
EXPORT jint Java_android_media_MediaCodec_native_1dequeueOutputBuffer(JNIEnv *env, jobject self, jlong codec, jobject, jobject info)
{
	atltv_codec_output out;
	if (!atltv_codec_dequeue(codec_of(codec), &out))
		return 1;
	jclass cls = find_class(env, "android/media/MediaCodec$BufferInfo");
	static jfieldID offset = env->GetFieldID(cls, "offset", "I");
	static jfieldID size = env->GetFieldID(cls, "size", "I");
	static jfieldID pts = env->GetFieldID(cls, "presentationTimeUs", "J");
	static jfieldID flags = env->GetFieldID(cls, "flags", "I");
	env->SetIntField(info, offset, 0);
	env->SetIntField(info, size, out.size);
	env->SetLongField(info, pts, out.pts_us);
	env->SetIntField(info, flags, out.flags);
	if (!out.width)
		return 0;
	static jclass codec_class = find_class(env, "android/media/MediaCodec");
	static jfieldID width = env->GetFieldID(codec_class, "outputWidth", "I");
	static jfieldID height = env->GetFieldID(codec_class, "outputHeight", "I");
	env->SetIntField(self, width, out.width);
	env->SetIntField(self, height, out.height);
	return 2;
}

EXPORT void Java_android_media_MediaCodec_native_1releaseOutputBuffer(JNIEnv *, jobject, jlong codec, jobject, jboolean render, jlong pts_us, jlong time_ns)
{
	atltv_codec_rendered(codec_of(codec), render, pts_us, time_ns);
}

EXPORT void Java_android_media_MediaCodec_native_1flush(JNIEnv *, jobject, jlong codec) { atltv_codec_flush(codec_of(codec)); }

EXPORT jint Java_android_media_MediaCodec_native_1error(JNIEnv *, jobject, jlong codec) { return atltv_codec_error(codec_of(codec)); }

// A video codec that outputs to a surface that is not on the display (the DummySurface of ExoPlayer) shows nothing, as on Android.
EXPORT void Java_android_media_MediaCodec_native_1setSurface(JNIEnv *env, jobject, jlong codec, jobject surface)
{
	ANativeWindow *window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
	const bool on_display = window && surface::on_display(window);
	if (window)
		ANativeWindow_release(window);
	atltv_codec_set_visible(codec_of(codec), on_display);
}

EXPORT void Java_android_media_MediaCodec_native_1release(JNIEnv *, jobject, jlong codec) { atltv_codec_release(codec_of(codec)); }

EXPORT jint Java_android_media_MediaCodec_native_1player_1state(JNIEnv *, jobject, jlong codec) { return atltv_codec_player_state(codec_of(codec)); }

EXPORT void Java_android_media_MediaCodec_native_1player_1play(JNIEnv *, jobject, jlong codec, jboolean play) { atltv_codec_play(codec_of(codec), play); }

EXPORT void Java_android_media_MediaCodec_native_1player_1seek(JNIEnv *, jobject, jlong codec, jlong ms) { atltv_codec_seek(codec_of(codec), ms); }

EXPORT void Java_android_media_MediaCodec_native_1player_1volume(JNIEnv *, jobject, jlong codec, jfloat volume) { atltv_codec_set_volume(codec_of(codec), volume * app_volume_gain()); }

EXPORT void Java_android_media_MediaCodec_native_1player_1speed(JNIEnv *, jobject, jlong codec, jfloat speed) { atltv_codec_set_speed(codec_of(codec), speed); }

EXPORT jlong Java_android_media_MediaCodec_native_1player_1take_1seek(JNIEnv *, jobject, jlong codec) { return atltv_codec_take_seek(codec_of(codec)); }

EXPORT jlong Java_android_media_MediaCodec_native_1player_1position(JNIEnv *, jobject, jlong codec) { return atltv_codec_position(codec_of(codec)); }
