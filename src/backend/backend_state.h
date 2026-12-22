#pragma once

#include <pthread.h>

#include <atomic>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

#include <GrDirectContext.h>
#include <SkPicture.h>
#include <SkSurface.h>

#include "backend.h"

#pragma GCC visibility push(hidden)

struct Backend {
	JavaVM *vm = nullptr;
	atltv_host *host = nullptr;
	pthread_t main_thread;
	int wake_fd = -1;
	std::atomic<bool> quit{false};
	int64_t quit_at_us = -1;
	bool has_activity = false;
	bool instrumented = false;
	// Another app covers the window, so the app stays without a visible activity.
	bool hidden = false;
	bool closing = false;
	std::string data_dir;
	int64_t start_us = 0;
	sk_sp<GrDirectContext> gr;
	sk_sp<SkSurface> surface;
	sk_sp<SkPicture> starting_window;
	// A window of the app has replaced the starting window.
	bool app_shown = false;
	struct {
		int64_t start_us, last_us, draw_us, gpu_us, busy_us, busy_max_us;
		int frames, busy_frames;
	} stats{};
	std::mutex tasks_lock;
	std::vector<std::function<void(JNIEnv *)>> tasks;
	std::atomic<bool> looping{false};
	std::atomic<bool> exiting{false};
	std::atomic<bool> parked{false};
};

extern Backend backend;
extern std::vector<int64_t> capture_at;
extern std::vector<int64_t> capture_after_start_ms;

void wake();
bool init_gl();
jobject call_static_object(JNIEnv *env, const char *cls, const char *name, const char *sig, ...);
void call_static_void(JNIEnv *env, const char *cls, const char *name, const char *sig);
jboolean call_bool(JNIEnv *env, jobject obj, const char *name, const char *sig, ...);
[[noreturn]] void die_of_uncaught_exception(JNIEnv *env, jthrowable e);
std::string system_property(JNIEnv *env, const char *key);
void update_method_trace(JNIEnv *env);
// The main thread handles work after watchdog_busy and waits for work after watchdog_idle.
void watchdog_busy();
void watchdog_idle();
void arm_captures_after_start();
void write_capture(int width, int height);
void on_key(void *, int code, int pressed);
void on_touch(void *, int action, int x, int y);

#pragma GCC visibility pop
