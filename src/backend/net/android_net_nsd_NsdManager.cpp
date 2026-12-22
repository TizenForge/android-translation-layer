#include "backend.h"

EXPORT jlong Java_android_net_nsd_NsdManager_native_1browse(JNIEnv *env, jclass, jstring type)
{
	return reinterpret_cast<jlong>(atltv_nsd_browse(utf8_of(env, type).c_str()));
}

EXPORT jlong Java_android_net_nsd_NsdManager_native_1resolve(JNIEnv *env, jclass, jstring name, jstring type)
{
	return reinterpret_cast<jlong>(atltv_nsd_resolve(utf8_of(env, name).c_str(), utf8_of(env, type).c_str(), nullptr));
}

EXPORT jlong Java_android_net_nsd_NsdManager_native_1register(JNIEnv *env, jclass, jstring name, jstring type, jint port, jbyteArray txt)
{
	jsize length = env->GetArrayLength(txt);
	if (length > 0xffff)
		return 0;
	std::vector<jbyte> record(length);
	env->GetByteArrayRegion(txt, 0, length, record.data());
	return reinterpret_cast<jlong>(atltv_nsd_register(utf8_of(env, name).c_str(), utf8_of(env, type).c_str(), port, record.data(), length));
}

// An empty array when no event came in the time, null when the operation ended.
EXPORT jbyteArray Java_android_net_nsd_NsdManager_native_1next(JNIEnv *env, jclass, jlong operation, jint timeout)
{
	std::vector<uint8_t> event(0x10000 + 4096);
	ssize_t length = atltv_nsd_next(reinterpret_cast<atltv_nsd *>(operation), event.data(), event.size(), timeout);
	if (length < 0)
		return nullptr;
	jbyteArray array = env->NewByteArray(length);
	if (array)
		env->SetByteArrayRegion(array, 0, length, reinterpret_cast<const jbyte *>(event.data()));
	return array;
}

EXPORT void Java_android_net_nsd_NsdManager_native_1close(JNIEnv *, jclass, jlong operation)
{
	atltv_nsd_close(reinterpret_cast<atltv_nsd *>(operation));
}
