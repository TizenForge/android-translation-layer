#include "backend.h"

#include <atomic>
#include <mutex>
#include <string>

/* The ART liblog reads ANDROID_LOG_TAGS only once at start, so the app libraries log through these bionic_ symbols instead. */

int native_log_priority = 4;

struct log_message {
	size_t struct_size;
	int32_t buffer_id;
	int32_t priority;
	const char *tag;
	const char *file;
	uint32_t line;
	const char *message;
};

typedef void (*log_function)(const log_message *);
typedef void (*abort_function)(const char *);

static void write_to_stderr(const log_message *message);
static void abort_process(const char *) { abort(); }

static std::atomic<log_function> logger{write_to_stderr};
static std::atomic<abort_function> aborter{abort_process};
static std::atomic<int> minimum_priority{-1};
static std::mutex default_tag_lock;
static std::string default_tag;

static bool is_loggable(int priority)
{
	int minimum = minimum_priority;
	return priority >= (minimum < 0 ? native_log_priority : minimum);
}

static void write_to_stderr(const log_message *message)
{
	static const char levels[] = "??VDIWEFS";
	int priority = message->priority;
	log_time();
	fprintf(stderr, "%c %s: %s\n", priority >= 0 && priority <= 8 ? levels[priority] : '?', message->tag ? message->tag : "", message->message);
}

static void write_message(log_message *message)
{
	if (!message->message || !is_loggable(message->priority))
		return;
	std::string tag;
	if (!message->tag) {
		std::lock_guard<std::mutex> guard(default_tag_lock);
		tag = default_tag;
		message->tag = tag.c_str();
	}
	logger.load()(message);
}

static int native_log_write(int priority, const char *tag, const char *text)
{
	if (!is_loggable(priority) || !text)
		return 0;
	log_message message = {sizeof(message), 0, priority, tag, nullptr, 0, text};
	write_message(&message);
	return 1;
}

static int native_log_vprint(int priority, const char *tag, const char *fmt, va_list args)
{
	if (!is_loggable(priority))
		return 0;
	char text[1024];
	vsnprintf(text, sizeof(text), fmt, args);
	return native_log_write(priority, tag, text);
}

EXPORT int bionic___android_log_write(int priority, const char *tag, const char *text) { return native_log_write(priority, tag, text); }
EXPORT int bionic___android_log_buf_write(int, int priority, const char *tag, const char *text) { return native_log_write(priority, tag, text); }
EXPORT int bionic___android_log_vprint(int priority, const char *tag, const char *fmt, va_list args) { return native_log_vprint(priority, tag, fmt, args); }

EXPORT int bionic___android_log_print(int priority, const char *tag, const char *fmt, ...)
{
	va_list args;
	va_start(args, fmt);
	int n = native_log_vprint(priority, tag, fmt, args);
	va_end(args);
	return n;
}

EXPORT int bionic___android_log_buf_print(int, int priority, const char *tag, const char *fmt, ...)
{
	va_list args;
	va_start(args, fmt);
	int n = native_log_vprint(priority, tag, fmt, args);
	va_end(args);
	return n;
}

EXPORT int bionic___android_log_is_loggable(int priority, const char *, int) { return is_loggable(priority); }

EXPORT void __android_log_write_log_message(log_message *message) { write_message(message); }
EXPORT void __android_log_logd_logger(const log_message *message) { write_to_stderr(message); }
EXPORT void __android_log_stderr_logger(const log_message *message) { write_to_stderr(message); }
EXPORT void __android_log_set_logger(log_function function) { logger = function ? function : write_to_stderr; }
EXPORT void __android_log_set_aborter(abort_function function) { aborter = function ? function : abort_process; }
EXPORT void __android_log_call_aborter(const char *message) { aborter.load()(message); }
EXPORT int32_t __android_log_set_minimum_priority(int32_t priority) { return minimum_priority.exchange(priority); }
EXPORT int32_t __android_log_get_minimum_priority() { return minimum_priority; }

EXPORT void __android_log_set_default_tag(const char *tag)
{
	std::lock_guard<std::mutex> guard(default_tag_lock);
	default_tag = tag ? tag : "";
}
