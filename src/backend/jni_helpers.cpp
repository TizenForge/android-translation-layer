#include <unistd.h>

#include "backend_state.h"
#include "compat/util.h"

std::string utf8_of(const char16_t *in, size_t length)
{
	std::string out;
	out.reserve(length);
	for (size_t i = 0; i < length; i++) {
		uint32_t c = in[i];
		if (c >= 0xd800 && c <= 0xdbff && i + 1 < length && in[i + 1] >= 0xdc00 && in[i + 1] <= 0xdfff)
			c = 0x10000 + ((c - 0xd800) << 10) + (in[++i] - 0xdc00);
		else if (c >= 0xd800 && c <= 0xdfff)
			c = 0xfffd;
		if (c < 0x80) {
			out += char(c);
		} else if (c < 0x800) {
			out += char(0xc0 | c >> 6);
			out += char(0x80 | (c & 0x3f));
		} else if (c < 0x10000) {
			out += char(0xe0 | c >> 12);
			out += char(0x80 | (c >> 6 & 0x3f));
			out += char(0x80 | (c & 0x3f));
		} else {
			out += char(0xf0 | c >> 18);
			out += char(0x80 | (c >> 12 & 0x3f));
			out += char(0x80 | (c >> 6 & 0x3f));
			out += char(0x80 | (c & 0x3f));
		}
	}
	return out;
}

std::string utf8_of(JNIEnv *env, jstring value)
{
	if (!value)
		return {};
	std::u16string in(env->GetStringLength(value), u'\0');
	env->GetStringRegion(value, 0, jsize(in.size()), reinterpret_cast<jchar *>(in.data()));
	return utf8_of(in.data(), in.size());
}

jobject call_static_object(JNIEnv *env, const char *cls, const char *name, const char *sig, ...)
{
	va_list args;
	va_start(args, sig);
	jclass c = find_class(env, cls);
	jobject result = env->CallStaticObjectMethodV(c, env->GetStaticMethodID(c, name, sig), args);
	va_end(args);
	check(env, name);
	return result;
}

void call_static_void(JNIEnv *env, const char *cls, const char *name, const char *sig)
{
	jclass c = find_class(env, cls);
	env->CallStaticVoidMethod(c, env->GetStaticMethodID(c, name, sig));
	check(env, name);
}

// As in AOSP, the exception leaves the main thread: the handlers of the thread run, and then the process ends as KillApplicationHandler ends it.
[[noreturn]] void die_of_uncaught_exception(JNIEnv *env, jthrowable e)
{
	LOG("uncaught exception on the main thread");
	jclass thread = find_class(env, "java/lang/Thread");
	jobject current = env->CallStaticObjectMethod(thread, env->GetStaticMethodID(thread, "currentThread", "()Ljava/lang/Thread;"));
	env->CallVoidMethod(current, env->GetMethodID(thread, "dispatchUncaughtException", "(Ljava/lang/Throwable;)V"), e);
	check(env, "Thread.dispatchUncaughtException");
	jclass process = find_class(env, "android/os/Process");
	jint pid = env->CallStaticIntMethod(process, env->GetStaticMethodID(process, "myPid", "()I"));
	env->CallStaticVoidMethod(process, env->GetStaticMethodID(process, "killProcess", "(I)V"), pid);
	check(env, "Process.killProcess");
	jclass system = find_class(env, "java/lang/System");
	env->CallStaticVoidMethod(system, env->GetStaticMethodID(system, "exit", "(I)V"), 10);
	check(env, "System.exit");
	_exit(10);
}

jboolean call_bool(JNIEnv *env, jobject obj, const char *name, const char *sig, ...)
{
	va_list args;
	va_start(args, sig);
	jmethodID method = env->GetMethodID(env->GetObjectClass(obj), name, sig);
	jboolean result = method ? env->CallBooleanMethodV(obj, method, args) : JNI_FALSE;
	va_end(args);
	check_uncaught(env, name);
	return result;
}

std::string system_property(JNIEnv *env, const char *key)
{
	jclass system = find_class(env, "java/lang/System");
	jstring name = env->NewStringUTF(key);
	auto value = static_cast<jstring>(env->CallStaticObjectMethod(system, env->GetStaticMethodID(system, "getProperty", "(Ljava/lang/String;)Ljava/lang/String;"), name));
	env->DeleteLocalRef(name);
	if (!value)
		return "";
	const char *chars = env->GetStringUTFChars(value, nullptr);
	std::string result = chars;
	env->ReleaseStringUTFChars(value, chars);
	env->DeleteLocalRef(value);
	return result;
}

void log_time()
{
	int64_t us = now_us();
	fprintf(stderr, "%lld.%03lld ", (long long)(us / 1000000), (long long)(us / 1000 % 1000));
}

JNIEnv *jni()
{
	JNIEnv *env = nullptr;
	backend.vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
	return env;
}

JavaVM *java_vm() { return backend.vm; }

void check(JNIEnv *env, const char *what)
{
	if (!env->ExceptionCheck())
		return;
	LOG("exception in %s", what);
	env->ExceptionDescribe();
	env->ExceptionClear();
}

void check_uncaught(JNIEnv *env, const char *what)
{
	jthrowable e = env->ExceptionOccurred();
	if (!e)
		return;
	env->ExceptionClear();
	LOG("exception in %s", what);
	die_of_uncaught_exception(env, e);
}

struct ClassCache {
	std::mutex mutex;
	std::unordered_map<std::string, jclass> classes;
};

// Never freed: app threads can still look up classes while exit runs the global destructors.
ClassCache &class_cache()
{
	static auto *cache = new ClassCache;
	return *cache;
}

jclass find_class(JNIEnv *env, const char *name)
{
	ClassCache &cache = class_cache();
	{
		std::lock_guard lock(cache.mutex);
		auto it = cache.classes.find(name);
		if (it != cache.classes.end())
			return it->second;
	}
	// FindClass can run a static initializer that calls find_class again, so it runs without the lock.
	jclass local = env->FindClass(name);
	if (!local) {
		check(env, name);
		return nullptr;
	}
	auto global = static_cast<jclass>(env->NewGlobalRef(local));
	env->DeleteLocalRef(local);
	std::lock_guard lock(cache.mutex);
	auto [it, added] = cache.classes.emplace(name, global);
	if (!added)
		env->DeleteGlobalRef(global);
	return it->second;
}

// A lookup by name scans the fields of each class up the tree, and the views call this for each child in each frame.
static jfieldID field(JNIEnv *env, jobject obj, const char *name, const char *type)
{
	// Never freed, as each static of the backend: the main thread can still draw while an app thread runs exit().
	static auto &mutex = *new std::mutex;
	static auto &cache = *new std::map<std::pair<std::string, std::string>, std::vector<std::pair<jclass, jfieldID>>>;
	std::lock_guard lock(mutex);
	auto &known = cache[{name, type}];
	for (auto &[cls, id] : known)
		if (env->IsInstanceOf(obj, cls))
			return id;
	jclass cls = env->GetObjectClass(obj);
	jfieldID id = env->GetFieldID(cls, name, type);
	if (!id) {
		env->ExceptionClear();
		env->DeleteLocalRef(cls);
		LOG("no field %s %s", name, type);
		return nullptr;
	}
	while (jclass super = env->GetSuperclass(cls)) {
		bool declared_above = env->GetFieldID(super, name, type) == id;
		env->ExceptionClear();
		if (!declared_above) {
			env->DeleteLocalRef(super);
			break;
		}
		env->DeleteLocalRef(cls);
		cls = super;
	}
	known.emplace_back(static_cast<jclass>(env->NewGlobalRef(cls)), id);
	env->DeleteLocalRef(cls);
	return id;
}

jlong long_field(JNIEnv *env, jobject obj, const char *name) { return env->GetLongField(obj, field(env, obj, name, "J")); }
int int_field(JNIEnv *env, jobject obj, const char *name) { return env->GetIntField(obj, field(env, obj, name, "I")); }
bool bool_field(JNIEnv *env, jobject obj, const char *name) { return env->GetBooleanField(obj, field(env, obj, name, "Z")); }
float float_field(JNIEnv *env, jobject obj, const char *name) { return env->GetFloatField(obj, field(env, obj, name, "F")); }
jobject object_field(JNIEnv *env, jobject obj, const char *name, const char *type) { return env->GetObjectField(obj, field(env, obj, name, type)); }

extern "C" void atltv_stub_called(const char *name)
{
	static auto &seen = *new std::unordered_map<std::string, bool>;
	if (!seen.emplace(name, true).second)
		return;
	LOG("stub: %s", name);
}

extern "C" JNIEnv *get_jni_env(void) { return jni(); }

extern "C" jclass atltv_cached_class(JNIEnv *env, const char *name) { return find_class(env, name); }

extern "C" int android_log_printf(android_LogPriority prio, const char *tag, const char *fmt, ...)
{
	if (prio < ANDROID_LOG_INFO)
		return 0;
	va_list args;
	va_start(args, fmt);
	fprintf(stderr, "%s: ", tag);
	int n = vfprintf(stderr, fmt, args);
	va_end(args);
	return n;
}

// NewStringUTF needs modified UTF-8, and a label can have any character.
jstring java_text(JNIEnv *env, const std::string &text)
{
	jbyteArray bytes = env->NewByteArray(static_cast<jsize>(text.size()));
	env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
	jclass string = env->FindClass("java/lang/String");
	return static_cast<jstring>(env->NewObject(string, env->GetMethodID(string, "<init>", "([B)V"), bytes));
}
