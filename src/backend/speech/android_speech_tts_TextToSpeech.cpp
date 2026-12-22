#include "speech.h"

EXPORT jlong Java_android_speech_tts_TextToSpeech_native_1create(JNIEnv *env, jobject self)
{
	jweak java = env->NewWeakGlobalRef(self);
	atltv_tts *tts = atltv_tts_create(java);
	if (!tts)
		env->DeleteWeakGlobalRef(java);
	return handle(tts);
}

EXPORT void Java_android_speech_tts_TextToSpeech_native_1destroy(JNIEnv *, jclass, jlong tts)
{
	release_on_main(atltv_tts_destroy(ptr<atltv_tts>(tts)));
}

EXPORT jint Java_android_speech_tts_TextToSpeech_native_1speak(JNIEnv *env, jclass, jlong tts, jstring text, jstring language, jint voice, jint speed)
{
	std::string t = utf(env, text), l = utf(env, language);
	return atltv_tts_speak(ptr<atltv_tts>(tts), t.c_str(), language ? l.c_str() : nullptr, voice, speed);
}

EXPORT jboolean Java_android_speech_tts_TextToSpeech_native_1stop(JNIEnv *, jclass, jlong tts)
{
	return atltv_tts_stop(ptr<atltv_tts>(tts));
}

EXPORT jstring Java_android_speech_tts_TextToSpeech_native_1voices(JNIEnv *env, jclass, jlong tts)
{
	return take_text(env, atltv_tts_voices(ptr<atltv_tts>(tts)));
}

EXPORT jstring Java_android_speech_tts_TextToSpeech_native_1default_1voice(JNIEnv *env, jclass, jlong tts)
{
	return take_text(env, atltv_tts_default_voice(ptr<atltv_tts>(tts)));
}
