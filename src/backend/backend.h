#pragma once

#include <jni.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <functional>
#include <memory>
#include <string>
#include <vector>

#include "host.h"

#define EXPORT extern "C" JNIEXPORT

void log_time();
void on_media_started();

#define LOG(...)                                \
	do {                                        \
		log_time();                             \
		fprintf(stderr, "atltv: " __VA_ARGS__); \
		fputc('\n', stderr);                    \
	} while (0)

template <typename T> static inline T *ptr(jlong value) { return reinterpret_cast<T *>(static_cast<intptr_t>(value)); }
template <typename T> static inline jlong handle(T *value) { return static_cast<jlong>(reinterpret_cast<intptr_t>(value)); }

JNIEnv *jni();
JavaVM *java_vm();
void check(JNIEnv *env, const char *what);
// For calls into app code: an exception ends the process as an uncaught exception of the main thread ends it on Android.
void check_uncaught(JNIEnv *env, const char *what);
// Set by exit() of the app libraries, so that the exit handler limits the time of an exit on the main thread too.
extern std::atomic<bool> native_exit_called;
jclass find_class(JNIEnv *env, const char *name);
jlong long_field(JNIEnv *env, jobject obj, const char *name);
int int_field(JNIEnv *env, jobject obj, const char *name);
bool bool_field(JNIEnv *env, jobject obj, const char *name);
float float_field(JNIEnv *env, jobject obj, const char *name);
jobject object_field(JNIEnv *env, jobject obj, const char *name, const char *type);
float display_density(JNIEnv *env);
void request_quit();
void request_quit_when_idle();
void on_host_visibility(int visible);
bool on_main_thread();
// Runs the task on the thread of atltv_main. Any thread can call it.
void run_on_main(std::function<void(JNIEnv *)> task);
const char *app_data_dir();
atltv_host *backend_host();
int64_t now_us();
bool audio_muted();
// The gain of the app volume that AudioManager sets. The TV volume does not change.
float app_volume_gain();

// The functions of struct atltv_backend in media_host.cpp, webkit/android_webkit_WebView.cpp and speech/.
void media_log(const char *line);
const char *media_data_dir();
void media_surface(uint32_t *surface, int *width, int *height);
void media_composite();
void media_started();
bool media_muted();
void web_load_changed(void *java, int state, const char *url);
void web_invalidate(void *java);
void web_unhandled_key(void *java, int code);
void web_port_message(void *java, const char *message);
void web_received_error(void *java, int code, const char *description, const char *url, bool started);
void web_should_override(void *java, const char *url, const char *method, bool redirect, const atltv_web_question *question);
void web_result(void *callback, const char *value);
void web_release(void *java);
void web_progress(void *java, int percent);
void web_history(void *java, const char *const *items, size_t count, int current, bool reload);
void web_text_found(void *java, int count);
void web_download(void *java, const char *url);
void speech_event(void *java, int kind, int number, int code, const char *text);
void audio_devices_changed(void);
void voice_guide_changed(void);
void notification_event(int number, int event);
void apps_changed(void);
void home_requested(void);
void intent_received(const char *text);
void low_memory(int warning);
void message_shown(const char *text);
void inputs_changed(void);
void storages_changed(void);
void display_changed(bool on);
void drm_event(int session, int event);
jstring java_text(JNIEnv *env, const std::string &text);

// A PCM output of the host library.
struct AudioOut {
	atltv_audio_out *handle = nullptr;
	bool prepared() const { return handle && atltv_audio_out_prepared(handle); }
};
bool audio_out_open(AudioOut &o, int rate, int channels);
void audio_out_close(AudioOut &o);
void audio_out_play(AudioOut &o, bool play);
void stereo_weights(int bit, int index, float &left, float &right);
// Logs the peak of the app PCM every 5 s, before the mute, so a muted run shows that the app makes sound.
void log_pcm_level(const void *pcm, size_t bytes);

void native_gl_init();
void *native_gl_display();
void *native_gl_window_config();
void *real_egl_symbol(const char *name);
bool native_gl_active();
bool native_gl_main_thread();
void native_gl_lend(bool lend);
void webview_prewarm(JNIEnv *env);
int native_gl_swaps();
extern int native_log_priority;
// The output of the input reader. Main thread only.
void dispatch_input_key(int device_id, int source, int code, int scan_code, bool pressed, int repeat, int meta, int flags, int64_t down_ms, int64_t event_ms);
void dispatch_input_motion(int device_id, int source, int action, int meta, int buttons, int64_t event_ms, const std::vector<int> &axes, const std::vector<float> &values);
void input_start(atltv_host *host);
void input_replay_key(int key_code, bool pressed);
bool input_key_held();

// True when the panel shows HDR, from the display service of server/.
bool display_hdr();
// True when the panel also shows HDR10+.
bool display_hdr10_plus();
// GetStringUTFChars gives modified UTF-8, which Skia and EWK read as invalid bytes. An unpaired surrogate becomes U+FFFD.
std::string utf8_of(JNIEnv *env, jstring value);
std::string utf8_of(const char16_t *text, size_t length);
