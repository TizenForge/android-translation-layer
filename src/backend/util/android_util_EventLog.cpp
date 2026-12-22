#include "backend.h"

/* There is no event log. A write gives the size of the record, as if it was stored, and a read finds nothing. */

static constexpr jint TAG_AND_TYPE = 5;

EXPORT jint Java_android_util_EventLog_writeEvent__II(JNIEnv *, jclass, jint, jint) { return TAG_AND_TYPE + sizeof(jint); }
EXPORT jint Java_android_util_EventLog_writeEvent__IJ(JNIEnv *, jclass, jint, jlong) { return TAG_AND_TYPE + sizeof(jlong); }
EXPORT jint Java_android_util_EventLog_writeEvent__IF(JNIEnv *, jclass, jint, jfloat) { return TAG_AND_TYPE + sizeof(jfloat); }

EXPORT jint Java_android_util_EventLog_writeEvent__ILjava_lang_String_2(JNIEnv *env, jclass, jint, jstring value)
{
	return TAG_AND_TYPE + sizeof(jint) + (value ? env->GetStringUTFLength(value) : 4);
}

EXPORT jint Java_android_util_EventLog_writeEvent__I_3Ljava_lang_Object_2(JNIEnv *env, jclass, jint, jobjectArray list)
{
	if (!list)
		return Java_android_util_EventLog_writeEvent__ILjava_lang_String_2(env, nullptr, 0, nullptr);
	jint size = TAG_AND_TYPE + 1;
	jclass string = env->FindClass("java/lang/String"), integer = env->FindClass("java/lang/Integer");
	jclass long_class = env->FindClass("java/lang/Long"), float_class = env->FindClass("java/lang/Float");
	for (jsize i = 0, count = env->GetArrayLength(list); i < count; i++) {
		jobject item = env->GetObjectArrayElement(list, i);
		if (!item)
			size += 1 + sizeof(jint) + 4;
		else if (env->IsInstanceOf(item, string))
			size += 1 + sizeof(jint) + env->GetStringUTFLength(static_cast<jstring>(item));
		else if (env->IsInstanceOf(item, integer) || env->IsInstanceOf(item, float_class))
			size += 1 + sizeof(jint);
		else if (env->IsInstanceOf(item, long_class))
			size += 1 + sizeof(jlong);
		else {
			env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), "Invalid payload item type");
			return -1;
		}
		env->DeleteLocalRef(item);
	}
	return size;
}

EXPORT void Java_android_util_EventLog_readEvents(JNIEnv *env, jclass, jintArray tags, jobject output)
{
	if (!tags || !output)
		env->ThrowNew(env->FindClass("java/lang/NullPointerException"), nullptr);
}

EXPORT void Java_android_util_EventLog_readEventsOnWrapping(JNIEnv *env, jclass type, jintArray tags, jlong, jobject output)
{
	Java_android_util_EventLog_readEvents(env, type, tags, output);
}
