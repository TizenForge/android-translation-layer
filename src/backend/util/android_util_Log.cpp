#include "backend.h"

#include <android/log.h>

// One line of the log holds this many bytes: LOGGER_ENTRY_MAX_PAYLOAD of liblog.
static constexpr jint MAX_PAYLOAD = 4068;

EXPORT jint Java_android_util_Log_println_1native(JNIEnv *env, jclass, jint, jint priority, jstring tag, jstring message)
{
	if (!message) {
		env->ThrowNew(env->FindClass("java/lang/NullPointerException"), "println needs a message");
		return -1;
	}
	static const char levels[] = "??VDIWEFS";
	const char *t = tag ? env->GetStringUTFChars(tag, nullptr) : nullptr;
	const char *m = env->GetStringUTFChars(message, nullptr);
	log_time();
	int written = fprintf(stderr, "%c %s: %s\n", priority >= 0 && priority < 9 ? levels[priority] : '?', t ? t : "", m);
	if (t)
		env->ReleaseStringUTFChars(tag, t);
	env->ReleaseStringUTFChars(message, m);
	return written;
}

static bool is_loggable(jint priority)
{
	static const char *const level = getenv("ATLTV_LOG_PRIORITY");
	static const int min_priority = level ? atoi(level) : 4;
	return priority >= min_priority;
}

EXPORT jboolean Java_android_util_Log_isLoggable(JNIEnv *, jclass, jstring tag, jint priority) { return tag && is_loggable(priority); }

namespace android {
bool android_util_Log_isVerboseLogEnabled(const char *) { return is_loggable(ANDROID_LOG_VERBOSE); }
}

EXPORT jint Java_android_util_Log_logger_1entry_1max_1payload_1native(JNIEnv *, jclass) { return MAX_PAYLOAD; }
