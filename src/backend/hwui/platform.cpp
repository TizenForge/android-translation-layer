#include <stdarg.h>
#include <stdio.h>
#include <string.h>

#include <string>

#include <android-base/properties.h>
#include <android/log.h>
#include <cutils/properties.h>
#include <hwui/Typeface.h>
#include <minikin/SystemFonts.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/JNIPlatformHelp.h>
#include <sys/system_properties.h>

#include "graphics_jni_helpers.h"

// The helpers of libnativehelper and the properties that this code uses. All properties keep their default value.
extern "C" int jniRegisterNativeMethods(C_JNIEnv *c_env, const char *class_name, const JNINativeMethod *methods, int count)
{
	JNIEnv *env = (JNIEnv *)c_env;
	jclass clazz = env->FindClass(class_name);
	LOG_ALWAYS_FATAL_IF(!clazz, "no class %s", class_name);
	for (int i = 0; i < count; i++) {
		if (env->RegisterNatives(clazz, methods + i, 1) < 0) {
			ALOGE("%s has no native method %s%s", class_name, methods[i].name, methods[i].signature);
			env->ExceptionClear();
		}
	}
	env->DeleteLocalRef(clazz);
	return 0;
}

extern "C" int jniThrowException(C_JNIEnv *c_env, const char *class_name, const char *message)
{
	JNIEnv *env = (JNIEnv *)c_env;
	env->ExceptionClear();
	jclass clazz = env->FindClass(class_name);
	if (!clazz)
		return -1;
	int result = env->ThrowNew(clazz, message);
	env->DeleteLocalRef(clazz);
	return result;
}

int jniThrowExceptionFmt(C_JNIEnv *env, const char *class_name, const char *format, va_list args)
{
	char message[512];
	vsnprintf(message, sizeof(message), format, args);
	return jniThrowException(env, class_name, message);
}

int jniThrowNullPointerException(C_JNIEnv *env, const char *message)
{
	return jniThrowException(env, "java/lang/NullPointerException", message);
}

int jniThrowRuntimeException(C_JNIEnv *env, const char *message)
{
	return jniThrowException(env, "java/lang/RuntimeException", message);
}

int jniThrowIOException(C_JNIEnv *env, int error)
{
	return jniThrowException(env, "java/io/IOException", strerror(error));
}

int jniGetFDFromFileDescriptor(C_JNIEnv *c_env, jobject descriptor)
{
	JNIEnv *env = (JNIEnv *)c_env;
	if (!descriptor)
		return -1;
	jclass clazz = env->GetObjectClass(descriptor);
	return env->GetIntField(descriptor, env->GetFieldID(clazz, "descriptor", "I"));
}

void jniSetFileDescriptorOfFD(C_JNIEnv *c_env, jobject descriptor, int fd)
{
	JNIEnv *env = (JNIEnv *)c_env;
	jclass clazz = env->GetObjectClass(descriptor);
	env->SetIntField(descriptor, env->GetFieldID(clazz, "descriptor", "I"), fd);
	env->DeleteLocalRef(clazz);
}

jobject jniCreateFileDescriptor(C_JNIEnv *c_env, int fd)
{
	JNIEnv *env = (JNIEnv *)c_env;
	jclass clazz = env->FindClass("java/io/FileDescriptor");
	jobject descriptor = env->NewObject(clazz, env->GetMethodID(clazz, "<init>", "()V"));
	if (descriptor)
		env->SetIntField(descriptor, env->GetFieldID(clazz, "descriptor", "I"), fd);
	env->DeleteLocalRef(clazz);
	return descriptor;
}

jobject jniGetReferent(C_JNIEnv *c_env, jobject reference)
{
	JNIEnv *env = (JNIEnv *)c_env;
	jclass clazz = env->FindClass("java/lang/ref/Reference");
	jobject referent = env->CallObjectMethod(reference, env->GetMethodID(clazz, "get", "()Ljava/lang/Object;"));
	env->DeleteLocalRef(clazz);
	return referent;
}

void jniLogException(C_JNIEnv *c_env, int priority, const char *tag, jthrowable exception)
{
	JNIEnv *env = (JNIEnv *)c_env;
	jthrowable pending = env->ExceptionOccurred();
	env->ExceptionClear();
	if (!exception)
		exception = pending;
	jclass clazz = env->FindClass("android/util/Log");
	jmethodID trace = env->GetStaticMethodID(clazz, "getStackTraceString", "(Ljava/lang/Throwable;)Ljava/lang/String;");
	jstring text = (jstring)env->CallStaticObjectMethod(clazz, trace, exception);
	if (const char *chars = text ? env->GetStringUTFChars(text, nullptr) : nullptr) {
		__android_log_write(priority, tag, chars);
		env->ReleaseStringUTFChars(text, chars);
	}
	env->DeleteLocalRef(text);
	env->DeleteLocalRef(clazz);
	if (pending)
		env->Throw(pending);
}

int8_t property_get_bool(const char *key, int8_t default_value)
{
	return default_value;
}

int jniThrowErrnoException(JNIEnv *env, const char *function, int error)
{
	jclass clazz = env->FindClass("android/system/ErrnoException");
	jstring name = env->NewStringUTF(function);
	jthrowable exception = (jthrowable)env->NewObject(clazz, env->GetMethodID(clazz, "<init>", "(Ljava/lang/String;I)V"), name, error);
	return exception ? env->Throw(exception) : -1;
}

namespace android::base {

std::string GetProperty(const std::string &key, const std::string &default_value)
{
	return default_value;
}

bool GetBoolProperty(const std::string &key, bool default_value)
{
	return default_value;
}

template <typename T>
T GetIntProperty(const std::string &key, T default_value, T min, T max)
{
	return default_value;
}
template int GetIntProperty(const std::string &, int, int, int);

}

extern "C" JNIEXPORT void JNICALL Java_android_graphics_fonts_SystemFonts_nativeAddFontCollection(JNIEnv *, jclass, jlong typeface)
{
	minikin::SystemFonts::addFontMap(std::shared_ptr<minikin::FontCollection>(reinterpret_cast<android::Typeface *>(typeface)->fFontCollection));
}
