// The JNI code of android.media.MediaDrm and android.media.MediaCrypto. The DRM service of System holds the sessions.

#include <cstring>
#include <map>
#include <mutex>
#include <set>
#include <string>
#include <vector>

#include "backend.h"

namespace {

using Data = std::vector<uint8_t>;

struct Drm {
	uint8_t uuid[16];
	// The WeakReference of the Java object.
	jobject weak;
	std::set<int> sessions;
	Data certificate;
	std::map<std::string, std::string> properties;
};

// The values of MediaDrm.ErrorCodes.
enum {
	ERROR_UNKNOWN = 0,
	ERROR_SESSION_NOT_OPENED = 5,
	ERROR_LOST_STATE = 9,
};

enum {
	SECURITY_LEVEL_UNKNOWN = 0,
	SECURITY_LEVEL_HW_SECURE_ALL = 5,
	SECURITY_LEVEL_MAX = 6,
};

// The values that MediaDrm.postEventFromNative reads.
enum {
	DRM_EVENT = 200,
	KEY_STATUS_CHANGE = 202,
	SESSION_LOST_STATE = 203,
};

const int EVENT_KEY_REQUIRED = 2;
const int KEY_TYPE_STREAMING = 1;
// The limit of the service is not known to the app, so this is the usual value of a Widevine device.
const int MAX_SESSIONS = 16;
const char SESSION_PREFIX[] = "atl-";

std::mutex lock;
std::map<jlong, std::shared_ptr<Drm>> drms;
jlong last_drm;

void raise(JNIEnv *env, const char *cls, const char *text) { env->ThrowNew(find_class(env, cls), text); }

void raise_state(JNIEnv *env, int code, const char *text)
{
	jclass cls = find_class(env, "android/media/MediaDrm$MediaDrmStateException");
	static jmethodID make = env->GetMethodID(cls, "<init>", "(ILjava/lang/String;)V");
	auto exception = static_cast<jthrowable>(env->NewObject(cls, make, code, env->NewStringUTF(text)));
	if (exception)
		env->Throw(exception);
}

void raise_code(JNIEnv *env, int code, const std::string &what)
{
	const std::string text = what + ": " + std::to_string(code);
	if (code == ATLTV_DRM_BAD_REQUEST)
		raise(env, "java/lang/IllegalArgumentException", text.c_str());
	else
		raise_state(env, code == ATLTV_DRM_UNAVAILABLE ? ERROR_LOST_STATE : ERROR_UNKNOWN, text.c_str());
}

void unsupported(JNIEnv *env, const char *what)
{
	raise(env, "java/lang/UnsupportedOperationException", (std::string(what) + " is not available on this device").c_str());
}

Data data_of(JNIEnv *env, jbyteArray array)
{
	Data data(array ? env->GetArrayLength(array) : 0);
	if (!data.empty())
		env->GetByteArrayRegion(array, 0, (jsize)data.size(), reinterpret_cast<jbyte *>(data.data()));
	return data;
}

jbyteArray array_of(JNIEnv *env, const uint8_t *data, size_t size)
{
	jbyteArray array = env->NewByteArray((jsize)size);
	if (array && size)
		env->SetByteArrayRegion(array, 0, (jsize)size, reinterpret_cast<const jbyte *>(data));
	return array;
}

std::string text_of(JNIEnv *env, jstring text)
{
	if (!text)
		return {};
	const char *chars = env->GetStringUTFChars(text, nullptr);
	std::string result = chars ? chars : "";
	if (chars)
		env->ReleaseStringUTFChars(text, chars);
	return result;
}

bool uuid_of(JNIEnv *env, jbyteArray array, uint8_t uuid[16])
{
	const Data data = data_of(env, array);
	if (data.size() != 16) {
		raise(env, "java/lang/IllegalArgumentException", "invalid UUID size, expected 16 bytes");
		return false;
	}
	memcpy(uuid, data.data(), 16);
	return true;
}

// Gives 0 for an ID that openSession did not make.
int session_of(const Data &id)
{
	const std::string text(id.begin(), id.end());
	if (text.rfind(SESSION_PREFIX, 0) != 0)
		return 0;
	return atoi(text.c_str() + strlen(SESSION_PREFIX));
}

jbyteArray session_id(JNIEnv *env, int session)
{
	const std::string text = SESSION_PREFIX + std::to_string(session);
	return array_of(env, reinterpret_cast<const uint8_t *>(text.data()), text.size());
}

std::shared_ptr<Drm> drm_of(JNIEnv *env, jobject self)
{
	if (!self) {
		raise(env, "java/lang/IllegalStateException", "MediaDrm obj is null");
		return nullptr;
	}
	const jlong number = long_field(env, self, "mNativeContext");
	{
		std::lock_guard guard(lock);
		auto it = drms.find(number);
		if (it != drms.end())
			return it->second;
	}
	raise(env, "java/lang/IllegalStateException", "MediaDrm obj is null");
	return nullptr;
}

// Gives 0 with an exception when the object has no such session.
int find_session(JNIEnv *env, const std::shared_ptr<Drm> &drm, jbyteArray id)
{
	if (!drm)
		return 0;
	if (!id) {
		raise(env, "java/lang/IllegalArgumentException", "sessionId is null");
		return 0;
	}
	const int session = session_of(data_of(env, id));
	{
		std::lock_guard guard(lock);
		if (drm->sessions.count(session))
			return session;
	}
	raise_state(env, ERROR_SESSION_NOT_OPENED, "the session is not open");
	return 0;
}

struct Hdcp {
	std::vector<std::string> levels;
	std::string connected() const { return levels.size() > 0 ? levels[0] : "Unknown"; }
	std::string max() const { return levels.size() > 1 ? levels[1] : "Unknown"; }
};

Hdcp hdcp_of(const Drm &drm)
{
	int session;
	{
		std::lock_guard guard(lock);
		session = drm.sessions.empty() ? 0 : *drm.sessions.begin();
	}
	Hdcp hdcp;
	atltv_drm_hdcp(session, drm.uuid, [](void *context, const uint8_t *text, size_t size) {
		static_cast<Hdcp *>(context)->levels.emplace_back(text, text + size);
	}, &hdcp);
	return hdcp;
}

// The values of MediaDrm.HdcpLevel.
jint hdcp_level(const std::string &text)
{
	static const std::map<std::string, jint> levels = {
		{"Unprotected", 1},
		{"HDCP-1.x", 2},
		{"HDCP-2.0", 3},
		{"HDCP-2.1", 4},
		{"HDCP-2.2", 5},
		{"HDCP-2.3", 6},
		{"Disconnected", 0x7fffffff},
	};
	auto level = levels.find(text);
	return level == levels.end() ? 0 : level->second;
}

jobject empty_list(JNIEnv *env)
{
	jclass cls = find_class(env, "java/util/ArrayList");
	static jmethodID make = env->GetMethodID(cls, "<init>", "()V");
	return env->NewObject(cls, make);
}

struct Keys {
	JNIEnv *env;
	jobject list;
	bool usable;
};

void add_key(void *context, const uint8_t *id, size_t size, int status)
{
	auto &keys = *static_cast<Keys *>(context);
	JNIEnv *env = keys.env;
	jclass cls = find_class(env, "android/media/MediaDrm$KeyStatus");
	static jmethodID make = env->GetMethodID(cls, "<init>", "([BI)V");
	static jmethodID add = env->GetMethodID(find_class(env, "java/util/ArrayList"), "add", "(Ljava/lang/Object;)Z");
	const int STATUS_EXPIRED = 1, RELEASED = 5;
	keys.usable |= status == 0;
	// Android has no status for a released key, and its value 5 is STATUS_USABLE_IN_FUTURE.
	jbyteArray bytes = array_of(env, id, size);
	jobject key = env->NewObject(cls, make, bytes, status == RELEASED ? STATUS_EXPIRED : status);
	env->CallBooleanMethod(keys.list, add, key);
	env->DeleteLocalRef(key);
	env->DeleteLocalRef(bytes);
}

void send_event(JNIEnv *env, int session, int event)
{
	jobject weak = nullptr;
	{
		std::lock_guard guard(lock);
		for (auto &[number, drm] : drms) {
			if (drm->sessions.count(session))
				weak = env->NewLocalRef(drm->weak);
		}
	}
	if (!weak)
		return;
	jclass cls = find_class(env, "android/media/MediaDrm");
	static jmethodID post = env->GetStaticMethodID(cls, "postEventFromNative", "(Ljava/lang/Object;III[B[BJLjava/util/List;Z)V");
	jbyteArray id = session_id(env, session);
	if (event == ATLTV_DRM_KEYS_CHANGED) {
		Keys keys = {env, empty_list(env), false};
		if (atltv_drm_keys(session, add_key, &keys) == 0)
			env->CallStaticVoidMethod(cls, post, weak, KEY_STATUS_CHANGE, 0, 0, id, nullptr, (jlong)0, keys.list, (jboolean)keys.usable);
	} else if (event == ATLTV_DRM_MESSAGE_NEEDED) {
		env->CallStaticVoidMethod(cls, post, weak, DRM_EVENT, EVENT_KEY_REQUIRED, 0, id, nullptr, (jlong)0, nullptr, (jboolean)false);
	} else {
		env->CallStaticVoidMethod(cls, post, weak, SESSION_LOST_STATE, 0, 0, id, nullptr, (jlong)0, nullptr, (jboolean)false);
	}
	check(env, "MediaDrm.postEventFromNative");
}

struct Request {
	JNIEnv *env;
	jbyteArray data;
};

void take_request(void *context, const uint8_t *data, size_t size)
{
	auto &request = *static_cast<Request *>(context);
	request.data = array_of(request.env, data, size);
}

std::string property(const Drm &drm, const std::string &name)
{
	auto it = drm.properties.find(name);
	return it == drm.properties.end() ? std::string() : it->second;
}

}

void drm_event(int session, int event)
{
	JNIEnv *env = nullptr;
	const bool attached = java_vm()->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK;
	if (attached && java_vm()->AttachCurrentThread(&env, nullptr) != JNI_OK)
		return;
	if (env->PushLocalFrame(16) == 0) {
		send_event(env, session, event);
		env->PopLocalFrame(nullptr);
	}
	if (attached)
		java_vm()->DetachCurrentThread();
}

EXPORT void Java_android_media_MediaDrm_native_1init(JNIEnv *, jclass) {}

EXPORT void Java_android_media_MediaDrm_native_1setup(JNIEnv *env, jobject self, jobject weak, jbyteArray uuid, jstring)
{
	auto drm = std::make_shared<Drm>();
	if (!uuid_of(env, uuid, drm->uuid))
		return;
	if (!atltv_drm_supported(drm->uuid)) {
		raise(env, "android/media/UnsupportedSchemeException", "Failed to instantiate drm object.");
		return;
	}
	drm->weak = env->NewGlobalRef(weak);
	drm->properties["securityLevel"] = "L1";
	static jfieldID context = env->GetFieldID(find_class(env, "android/media/MediaDrm"), "mNativeContext", "J");
	std::lock_guard guard(lock);
	drms[++last_drm] = drm;
	env->SetLongField(self, context, last_drm);
}

EXPORT void Java_android_media_MediaDrm_native_1release(JNIEnv *env, jobject self)
{
	static jfieldID context = env->GetFieldID(find_class(env, "android/media/MediaDrm"), "mNativeContext", "J");
	std::shared_ptr<Drm> drm;
	std::set<int> sessions;
	{
		std::lock_guard guard(lock);
		auto it = drms.find(env->GetLongField(self, context));
		env->SetLongField(self, context, 0);
		if (it == drms.end())
			return;
		drm = it->second;
		drms.erase(it);
		sessions.swap(drm->sessions);
	}
	for (int session : sessions)
		atltv_drm_close(session);
	env->DeleteGlobalRef(drm->weak);
}

EXPORT jbyteArray Java_android_media_MediaDrm_getSupportedCryptoSchemesNative(JNIEnv *env, jclass)
{
	const uint8_t WIDEVINE[16] = {0xed, 0xef, 0x8b, 0xa9, 0x79, 0xd6, 0x4a, 0xce, 0xa3, 0xc8, 0x27, 0xdc, 0xd5, 0x1d, 0x21, 0xed};
	return array_of(env, WIDEVINE, atltv_drm_supported(WIDEVINE) ? sizeof WIDEVINE : 0);
}

EXPORT jboolean Java_android_media_MediaDrm_isCryptoSchemeSupportedNative(JNIEnv *env, jclass, jbyteArray scheme, jstring mime, jint level)
{
	uint8_t uuid[16];
	if (!uuid_of(env, scheme, uuid))
		return false;
	const std::string type = text_of(env, mime);
	const bool known = type.empty() || type == "video/mp4" || type == "audio/mp4" || type == "video/webm" || type == "audio/webm";
	return known && level >= SECURITY_LEVEL_UNKNOWN && level <= SECURITY_LEVEL_HW_SECURE_ALL && atltv_drm_supported(uuid);
}

EXPORT jbyteArray Java_android_media_MediaDrm_openSessionNative(JNIEnv *env, jobject self, jint level)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return nullptr;
	if (level != SECURITY_LEVEL_MAX && (level <= SECURITY_LEVEL_UNKNOWN || level > SECURITY_LEVEL_HW_SECURE_ALL)) {
		raise(env, "java/lang/IllegalArgumentException", "Invalid security level");
		return nullptr;
	}
	bool sharing;
	{
		std::lock_guard guard(lock);
		sharing = property(*drm, "sessionSharing") == "enable";
	}
	const int session = atltv_drm_open(drm->uuid, sharing ? long_field(env, self, "mNativeContext") : 0);
	if (session <= 0) {
		raise_code(env, session, "Failed to open session");
		return nullptr;
	}
	Data certificate;
	{
		std::lock_guard guard(lock);
		certificate = drm->certificate;
	}
	if (!certificate.empty()) {
		const int code = atltv_drm_set_certificate(session, certificate.data(), certificate.size());
		if (code) {
			atltv_drm_close(session);
			raise_code(env, code, "Failed to set the service certificate");
			return nullptr;
		}
	}
	std::lock_guard guard(lock);
	drm->sessions.insert(session);
	return session_id(env, session);
}

EXPORT void Java_android_media_MediaDrm_closeSessionNative(JNIEnv *env, jobject self, jbyteArray id)
{
	auto drm = drm_of(env, self);
	const int session = find_session(env, drm, id);
	if (!session)
		return;
	{
		std::lock_guard guard(lock);
		drm->sessions.erase(session);
	}
	atltv_drm_close(session);
}

EXPORT jobject Java_android_media_MediaDrm_getKeyRequestNative(JNIEnv *env, jobject self, jbyteArray scope, jbyteArray init, jstring mime, jint type, jobject)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return nullptr;
	if (type != KEY_TYPE_STREAMING) {
		unsupported(env, "an offline license");
		return nullptr;
	}
	const int session = find_session(env, drm, scope);
	if (!session)
		return nullptr;
	const Data data = data_of(env, init);
	Request request = {env, nullptr};
	int kind = 0;
	const int code = atltv_drm_key_request(session, drm->uuid, data.data(), data.size(), text_of(env, mime).c_str(), &kind, take_request, &request);
	if (code) {
		raise_code(env, code, "Failed to get key request");
		return nullptr;
	}
	if (!request.data)
		return nullptr;
	jclass cls = find_class(env, "android/media/MediaDrm$KeyRequest");
	static jfieldID bytes = env->GetFieldID(cls, "mData", "[B");
	static jfieldID url = env->GetFieldID(cls, "mDefaultUrl", "Ljava/lang/String;");
	static jfieldID request_type = env->GetFieldID(cls, "mRequestType", "I");
	jobject result = env->AllocObject(cls);
	env->SetObjectField(result, bytes, request.data);
	env->SetObjectField(result, url, env->NewStringUTF(""));
	env->SetIntField(result, request_type, kind);
	return result;
}

EXPORT jbyteArray Java_android_media_MediaDrm_provideKeyResponse(JNIEnv *env, jobject self, jbyteArray scope, jbyteArray response)
{
	const int session = find_session(env, drm_of(env, self), scope);
	if (!session)
		return nullptr;
	if (!response) {
		raise(env, "java/lang/IllegalArgumentException", "key response is null");
		return nullptr;
	}
	const Data data = data_of(env, response);
	const int code = atltv_drm_update(session, data.data(), data.size());
	if (code > 0) {
		raise(env, "android/media/DeniedByServerException", ("Failed to handle key response: " + std::to_string(code)).c_str());
		return nullptr;
	}
	if (code) {
		raise_code(env, code, "Failed to handle key response");
		return nullptr;
	}
	// A streaming license has no key set ID.
	return env->NewByteArray(0);
}

EXPORT jobject Java_android_media_MediaDrm_queryKeyStatus(JNIEnv *env, jobject self, jbyteArray id)
{
	const int session = find_session(env, drm_of(env, self), id);
	if (!session)
		return nullptr;
	Keys keys = {env, empty_list(env), false};
	const int code = atltv_drm_keys(session, add_key, &keys);
	if (code) {
		raise_code(env, code, "Failed to query key status");
		return nullptr;
	}
	jclass cls = find_class(env, "java/util/HashMap");
	static jmethodID make = env->GetMethodID(cls, "<init>", "()V");
	static jmethodID put = env->GetMethodID(cls, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");
	jobject map = env->NewObject(cls, make);
	for (auto &[name, value] : {std::pair("LicenseType", "Streaming"), std::pair("PlayAllowed", keys.usable ? "True" : "False")})
		env->CallObjectMethod(map, put, env->NewStringUTF(name), env->NewStringUTF(value));
	return map;
}

EXPORT void Java_android_media_MediaDrm_restoreKeys(JNIEnv *env, jobject, jbyteArray, jbyteArray) { unsupported(env, "an offline license"); }

EXPORT void Java_android_media_MediaDrm_removeKeys(JNIEnv *env, jobject, jbyteArray) { unsupported(env, "the removal of keys"); }

EXPORT jobject Java_android_media_MediaDrm_getProvisionRequestNative(JNIEnv *env, jobject, jint, jstring)
{
	unsupported(env, "provisioning");
	return nullptr;
}

EXPORT jobject Java_android_media_MediaDrm_provideProvisionResponseNative(JNIEnv *env, jobject, jbyteArray)
{
	unsupported(env, "provisioning");
	return nullptr;
}

EXPORT jobject Java_android_media_MediaDrm_getOfflineLicenseKeySetIds(JNIEnv *env, jobject self) { return drm_of(env, self) ? empty_list(env) : nullptr; }

EXPORT void Java_android_media_MediaDrm_removeOfflineLicense(JNIEnv *env, jobject, jbyteArray) { raise(env, "java/lang/IllegalArgumentException", "no such license"); }

EXPORT jint Java_android_media_MediaDrm_getOfflineLicenseState(JNIEnv *env, jobject, jbyteArray)
{
	raise(env, "java/lang/IllegalArgumentException", "no such license");
	return 0;
}

EXPORT jobject Java_android_media_MediaDrm_getSecureStops(JNIEnv *env, jobject self) { return drm_of(env, self) ? empty_list(env) : nullptr; }

EXPORT jobject Java_android_media_MediaDrm_getSecureStopIds(JNIEnv *env, jobject self) { return drm_of(env, self) ? empty_list(env) : nullptr; }

EXPORT jbyteArray Java_android_media_MediaDrm_getSecureStop(JNIEnv *env, jobject, jbyteArray)
{
	raise(env, "java/lang/IllegalArgumentException", "no such secure stop");
	return nullptr;
}

EXPORT void Java_android_media_MediaDrm_releaseSecureStops(JNIEnv *, jobject, jbyteArray) {}

EXPORT void Java_android_media_MediaDrm_removeSecureStop(JNIEnv *, jobject, jbyteArray) {}

EXPORT void Java_android_media_MediaDrm_removeAllSecureStops(JNIEnv *, jobject) {}

EXPORT jint Java_android_media_MediaDrm_getConnectedHdcpLevel(JNIEnv *env, jobject self)
{
	auto drm = drm_of(env, self);
	return drm ? hdcp_level(hdcp_of(*drm).connected()) : 0;
}

EXPORT jint Java_android_media_MediaDrm_getMaxHdcpLevel(JNIEnv *env, jobject self)
{
	auto drm = drm_of(env, self);
	return drm ? hdcp_level(hdcp_of(*drm).max()) : 0;
}

EXPORT jint Java_android_media_MediaDrm_getOpenSessionCount(JNIEnv *env, jobject self)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return 0;
	std::lock_guard guard(lock);
	int count = 0;
	for (auto &[number, other] : drms)
		count += (int)other->sessions.size();
	return count;
}

EXPORT jint Java_android_media_MediaDrm_getMaxSessionCount(JNIEnv *env, jobject self) { return drm_of(env, self) ? MAX_SESSIONS : 0; }

EXPORT jint Java_android_media_MediaDrm_getSecurityLevel(JNIEnv *env, jobject self, jbyteArray id)
{
	return find_session(env, drm_of(env, self), id) ? SECURITY_LEVEL_HW_SECURE_ALL : SECURITY_LEVEL_UNKNOWN;
}

EXPORT jstring Java_android_media_MediaDrm_getPropertyString(JNIEnv *env, jobject self, jstring jname)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return nullptr;
	const std::string name = text_of(env, jname);
	// Apps parse the version. This is the version of the Widevine module of Android 12.
	static const std::map<std::string, std::string> values = {
		{"vendor", "Google"},
		{"version", "16.0.0"},
		{"description", "Widevine CDM"},
		{"algorithms", ""},
		{"maxNumberOfSessions", std::to_string(MAX_SESSIONS)},
	};
	if (name == "hdcpLevel" || name == "maxHdcpLevel") {
		const Hdcp hdcp = hdcp_of(*drm);
		return env->NewStringUTF((name == "hdcpLevel" ? hdcp.connected() : hdcp.max()).c_str());
	}
	auto value = values.find(name);
	if (value != values.end())
		return env->NewStringUTF(value->second.c_str());
	if (name == "securityLevel" || name == "privacyMode" || name == "sessionSharing" || name == "appId" || name == "origin") {
		std::lock_guard guard(lock);
		return env->NewStringUTF(property(*drm, name).c_str());
	}
	raise(env, "java/lang/IllegalArgumentException", ("Failed to get property: " + name).c_str());
	return nullptr;
}

EXPORT void Java_android_media_MediaDrm_setPropertyString(JNIEnv *env, jobject self, jstring jname, jstring value)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return;
	const std::string name = text_of(env, jname);
	if (name != "securityLevel" && name != "privacyMode" && name != "sessionSharing" && name != "appId" && name != "origin") {
		raise(env, "java/lang/IllegalArgumentException", ("Failed to set property: " + name).c_str());
		return;
	}
	const std::string text = text_of(env, value);
	std::lock_guard guard(lock);
	drm->properties[name] = text;
}

EXPORT jbyteArray Java_android_media_MediaDrm_getPropertyByteArray(JNIEnv *env, jobject self, jstring jname)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return nullptr;
	const std::string name = text_of(env, jname);
	if (name == "deviceUniqueId") {
		uint8_t id[32];
		if (atltv_drm_device_id(id))
			return array_of(env, id, sizeof id);
		raise_state(env, ERROR_UNKNOWN, "Failed to get property: deviceUniqueId");
		return nullptr;
	}
	if (name == "serviceCertificate") {
		std::lock_guard guard(lock);
		return array_of(env, drm->certificate.data(), drm->certificate.size());
	}
	raise(env, "java/lang/IllegalArgumentException", ("Failed to get property: " + name).c_str());
	return nullptr;
}

EXPORT void Java_android_media_MediaDrm_setPropertyByteArray(JNIEnv *env, jobject self, jstring jname, jbyteArray value)
{
	auto drm = drm_of(env, self);
	if (!drm)
		return;
	const std::string name = text_of(env, jname);
	if (name != "serviceCertificate") {
		raise(env, "java/lang/IllegalArgumentException", ("Failed to set property: " + name).c_str());
		return;
	}
	Data certificate = data_of(env, value);
	std::lock_guard guard(lock);
	drm->certificate = std::move(certificate);
}

EXPORT void Java_android_media_MediaDrm_setCipherAlgorithmNative(JNIEnv *env, jclass, jobject, jbyteArray, jstring) { unsupported(env, "a crypto session"); }

EXPORT void Java_android_media_MediaDrm_setMacAlgorithmNative(JNIEnv *env, jclass, jobject, jbyteArray, jstring) { unsupported(env, "a crypto session"); }

EXPORT jbyteArray Java_android_media_MediaDrm_encryptNative(JNIEnv *env, jclass, jobject, jbyteArray, jbyteArray, jbyteArray, jbyteArray)
{
	unsupported(env, "a crypto session");
	return nullptr;
}

EXPORT jbyteArray Java_android_media_MediaDrm_decryptNative(JNIEnv *env, jclass, jobject, jbyteArray, jbyteArray, jbyteArray, jbyteArray)
{
	unsupported(env, "a crypto session");
	return nullptr;
}

EXPORT jbyteArray Java_android_media_MediaDrm_signNative(JNIEnv *env, jclass, jobject, jbyteArray, jbyteArray, jbyteArray)
{
	unsupported(env, "a crypto session");
	return nullptr;
}

EXPORT jboolean Java_android_media_MediaDrm_verifyNative(JNIEnv *env, jclass, jobject, jbyteArray, jbyteArray, jbyteArray, jbyteArray)
{
	unsupported(env, "a crypto session");
	return false;
}

EXPORT jbyteArray Java_android_media_MediaDrm_signRSANative(JNIEnv *env, jclass, jobject, jbyteArray, jstring, jbyteArray, jbyteArray)
{
	unsupported(env, "a certificate");
	return nullptr;
}

EXPORT jobject Java_android_media_MediaDrm_getMetricsNative(JNIEnv *env, jobject self)
{
	if (!drm_of(env, self))
		return nullptr;
	jclass cls = find_class(env, "android/os/PersistableBundle");
	static jmethodID make = env->GetMethodID(cls, "<init>", "()V");
	return env->NewObject(cls, make);
}

// The normal decoders also take the protected packets, so an app does not need a ".secure" decoder.
EXPORT jboolean Java_android_media_MediaDrm_requiresSecureDecoder(JNIEnv *env, jobject self, jstring, jint)
{
	drm_of(env, self);
	return false;
}

EXPORT void Java_android_media_MediaDrm_setPlaybackId(JNIEnv *env, jobject self, jbyteArray id, jstring) { find_session(env, drm_of(env, self), id); }

EXPORT jobject Java_android_media_MediaDrm_getLogMessages(JNIEnv *env, jobject self) { return drm_of(env, self) ? empty_list(env) : nullptr; }

namespace {

void set_crypto_session(JNIEnv *env, jobject self, jbyteArray id)
{
	const int session = session_of(data_of(env, id));
	bool open = false;
	{
		std::lock_guard guard(lock);
		for (auto &[number, drm] : drms)
			open |= drm->sessions.count(session) > 0;
	}
	if (!open) {
		raise(env, "android/media/MediaCryptoException", "the session is not open");
		return;
	}
	static jfieldID context = env->GetFieldID(find_class(env, "android/media/MediaCrypto"), "mNativeContext", "J");
	env->SetLongField(self, context, session);
}

void clear_crypto(JNIEnv *env, jobject self)
{
	static jfieldID context = env->GetFieldID(find_class(env, "android/media/MediaCrypto"), "mNativeContext", "J");
	env->SetLongField(self, context, 0);
}

}

EXPORT void Java_android_media_MediaCrypto_native_1init(JNIEnv *, jclass) {}

EXPORT jboolean Java_android_media_MediaCrypto_isCryptoSchemeSupportedNative(JNIEnv *env, jclass, jbyteArray scheme)
{
	uint8_t uuid[16];
	return uuid_of(env, scheme, uuid) && atltv_drm_supported(uuid);
}

EXPORT void Java_android_media_MediaCrypto_native_1setup(JNIEnv *env, jobject self, jbyteArray scheme, jbyteArray session)
{
	uint8_t uuid[16];
	if (!uuid_of(env, scheme, uuid))
		return;
	if (!atltv_drm_supported(uuid)) {
		raise(env, "android/media/MediaCryptoException", "Failed to instantiate crypto object.");
		return;
	}
	set_crypto_session(env, self, session);
}

EXPORT void Java_android_media_MediaCrypto_setMediaDrmSession(JNIEnv *env, jobject self, jbyteArray session)
{
	if (!session) {
		raise(env, "java/lang/IllegalArgumentException", "sessionId is null");
		return;
	}
	set_crypto_session(env, self, session);
}

EXPORT jboolean Java_android_media_MediaCrypto_requiresSecureDecoderComponent(JNIEnv *, jobject, jstring) { return false; }

EXPORT void Java_android_media_MediaCrypto_release(JNIEnv *env, jobject self) { clear_crypto(env, self); }

EXPORT void Java_android_media_MediaCrypto_native_1finalize(JNIEnv *env, jobject self) { clear_crypto(env, self); }
