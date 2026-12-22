#pragma once

#include <jni.h>
#include <stdint.h>

#include "defines.h"

typedef enum android_LogPriority {
	ANDROID_LOG_UNKNOWN = 0,
	ANDROID_LOG_DEFAULT,
	ANDROID_LOG_VERBOSE,
	ANDROID_LOG_DEBUG,
	ANDROID_LOG_INFO,
	ANDROID_LOG_WARN,
	ANDROID_LOG_ERROR,
	ANDROID_LOG_FATAL,
	ANDROID_LOG_SILENT,
} android_LogPriority;

#ifdef __cplusplus
extern "C" {
#endif

JNIEnv *get_jni_env(void);
int android_log_printf(android_LogPriority prio, const char *tag, const char *fmt, ...);
jclass atltv_cached_class(JNIEnv *env, const char *name);

#ifdef __cplusplus
}
#endif

#define J_get_class__String(env)                    atltv_cached_class(env, "java/lang/String")
#define J_get_class__IndexOutOfBoundsException(env) atltv_cached_class(env, "java/lang/IndexOutOfBoundsException")
#define J_get_class__FileNotFoundException(env)     atltv_cached_class(env, "java/io/FileNotFoundException")
