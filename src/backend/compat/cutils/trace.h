#pragma once

#include <stdint.h>

#include <atomic>

#include <cutils/compiler.h>

// Tizen has no trace marker, so every trace call is a no-op.
#define ATRACE_TAG_NEVER 0
#define ATRACE_TAG_ALWAYS (1 << 0)
#define ATRACE_TAG_GRAPHICS (1 << 1)
#define ATRACE_TAG_INPUT (1 << 2)
#define ATRACE_TAG_VIEW (1 << 3)
#define ATRACE_TAG_RESOURCES (1 << 13)
#define ATRACE_TAG_DALVIK (1 << 14)

#define ATRACE_INIT()
#define ATRACE_GET_ENABLED_TAGS() UINT64_C(0)
#define ATRACE_ENABLED() false
#define ATRACE_BEGIN(name) ((void)(name))
#define ATRACE_END()
#define ATRACE_ASYNC_BEGIN(name, cookie) ((void)(name), (void)(cookie))
#define ATRACE_ASYNC_END(name, cookie) ((void)(name), (void)(cookie))
#define ATRACE_INT(name, value) ((void)(name), (void)(value))
#define ATRACE_INT64(name, value) ((void)(name), (void)(value))

static inline uint64_t atrace_get_enabled_tags() { return 0; }
static inline uint64_t atrace_is_tag_enabled(uint64_t) { return 0; }
static inline void atrace_begin(uint64_t, const char *) {}
static inline void atrace_end(uint64_t) {}
static inline void atrace_async_begin(uint64_t, const char *, int32_t) {}
static inline void atrace_async_end(uint64_t, const char *, int32_t) {}
static inline void atrace_int(uint64_t, const char *, int32_t) {}
static inline void atrace_int64(uint64_t, const char *, int64_t) {}
static inline void atrace_update_tags() {}
static inline void atrace_set_debuggable(bool) {}
static inline void atrace_set_tracing_enabled(bool) {}
