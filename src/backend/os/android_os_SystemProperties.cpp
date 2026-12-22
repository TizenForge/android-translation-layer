#include <dlfcn.h>
#include <stdio.h>
#include <sys/system_properties.h>

#include <algorithm>

#include "backend.h"

// The properties belong to the bionic libc of the app libraries, so the Java and the native side give the same values.
int __system_property_get(const char *name, char *value)
{
	static const auto get = [] {
		auto open = reinterpret_cast<void *(*)(const char *, int)>(dlsym(RTLD_DEFAULT, "bionic_dlopen"));
		auto find = reinterpret_cast<void *(*)(void *, const char *)>(dlsym(RTLD_DEFAULT, "bionic_dlsym"));
		void *libc = open && find ? open("libc.so", RTLD_NOW) : nullptr;
		void *function = libc ? find(libc, "__system_property_get") : nullptr;
		if (!function)
			LOG("no __system_property_get of bionic, so Build.VERSION.SDK_INT is 1");
		return reinterpret_cast<int (*)(const char *, char *)>(function);
	}();
	*value = 0;
	return get ? get(name, value) : 0;
}

// The libcutils function for the code of Android. Its buffers have the size PROP_VALUE_MAX.
extern "C" int property_get(const char *name, char *value, const char *default_value)
{
	int length = __system_property_get(name, value);
	if (length <= 0 && default_value)
		length = snprintf(value, PROP_VALUE_MAX, "%s", default_value);
	return std::min(length, PROP_VALUE_MAX - 1);
}

EXPORT jstring Java_android_os_SystemProperties_native_1get(JNIEnv *env, jclass, jstring key, jstring def)
{
	const char *name = env->GetStringUTFChars(key, nullptr);
	if (!name)
		return def;
	char value[PROP_VALUE_MAX];
	int len = __system_property_get(name, value);
	env->ReleaseStringUTFChars(key, name);
	return len > 0 ? env->NewStringUTF(value) : def;
}

EXPORT jstring Java_android_os_SystemProperties_native_1tizen(JNIEnv *env, jclass, jstring key)
{
	const char *name = env->GetStringUTFChars(key, nullptr);
	if (!name)
		return nullptr;
	char value[PROP_VALUE_MAX * 2];
	size_t len = atltv_system_info(name, value, sizeof(value));
	env->ReleaseStringUTFChars(key, name);
	return len > 0 ? env->NewStringUTF(value) : nullptr;
}

EXPORT jstring Java_android_os_SystemProperties_native_1setting(JNIEnv *env, jclass, jint which)
{
	char value[256];
	return atltv_system_setting(which, value, sizeof(value)) > 0 ? env->NewStringUTF(value) : nullptr;
}

EXPORT jint Java_android_os_SystemProperties_native_1gles_1version(JNIEnv *, jclass)
{
	return atltv_gles_version();
}
