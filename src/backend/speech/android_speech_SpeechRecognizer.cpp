#include "speech.h"

EXPORT jlong Java_android_speech_SpeechRecognizer_native_1create(JNIEnv *env, jobject self)
{
	jweak java = env->NewWeakGlobalRef(self);
	atltv_stt *stt = atltv_stt_create(java);
	if (!stt)
		env->DeleteWeakGlobalRef(java);
	return handle(stt);
}

EXPORT void Java_android_speech_SpeechRecognizer_native_1destroy(JNIEnv *, jclass, jlong stt)
{
	release_on_main(atltv_stt_destroy(ptr<atltv_stt>(stt)));
}

EXPORT jint Java_android_speech_SpeechRecognizer_native_1start(JNIEnv *env, jclass, jlong stt, jstring language, jboolean partial)
{
	std::string l = utf(env, language);
	return atltv_stt_start(ptr<atltv_stt>(stt), language ? l.c_str() : nullptr, partial);
}

EXPORT jboolean Java_android_speech_SpeechRecognizer_native_1stop(JNIEnv *, jclass, jlong stt, jboolean cancel)
{
	return atltv_stt_stop(ptr<atltv_stt>(stt), cancel);
}

EXPORT jboolean Java_android_speech_SpeechRecognizer_native_1available(JNIEnv *, jclass)
{
	return atltv_stt_available();
}
