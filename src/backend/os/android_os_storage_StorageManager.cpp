#include "backend.h"

#include <algorithm>
#include <string>

EXPORT jstring Java_android_os_storage_StorageManager_native_1volumes(JNIEnv *env, jclass)
{
	std::string text(4096, '\0');
	size_t length = atltv_storage_volumes(text.data(), text.size());
	if (length >= text.size()) {
		text.resize(length + 1);
		length = atltv_storage_volumes(text.data(), text.size());
	}
	text.resize(std::min(length, text.size() - 1));
	return env->NewStringUTF(text.c_str());
}
