#include "speech.h"

jstring take_text(JNIEnv *env, char *text)
{
	if (!text)
		return nullptr;
	jstring result = env->NewStringUTF(text);
	atltv_speech_text_free(text);
	return result;
}

std::string utf(JNIEnv *env, jstring value)
{
	if (!value)
		return {};
	const char *chars = env->GetStringUTFChars(value, nullptr);
	std::string result = chars ? chars : "";
	if (chars)
		env->ReleaseStringUTFChars(value, chars);
	return result;
}

void release_on_main(void *java)
{
	run_on_main([java](JNIEnv *env) { env->DeleteWeakGlobalRef(static_cast<jweak>(java)); });
}

void speech_event(void *java, int kind, int number, int code, const char *text)
{
	std::string t = text ? text : "";
	run_on_main([java, kind, number, code, t](JNIEnv *env) {
		jobject target = env->NewLocalRef(static_cast<jweak>(java));
		if (!target)
			return;
		jstring jtext = env->NewStringUTF(t.c_str());
		env->CallVoidMethod(target, env->GetMethodID(env->GetObjectClass(target), "internalEvent", "(IIILjava/lang/String;)V"), kind, number, code, jtext);
		check_uncaught(env, "speech internalEvent");
		env->DeleteLocalRef(jtext);
		env->DeleteLocalRef(target);
	});
}
