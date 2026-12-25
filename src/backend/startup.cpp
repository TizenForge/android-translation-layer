#include <dirent.h>
#include <link.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/eventfd.h>
#include <unistd.h>

#include <thread>

#include <SkPictureRecorder.h>

#include "backend_state.h"
#include "host.h"
#include "natives.h"

static void draw_starting_window(JNIEnv *env, jstring activity_class, jstring uri)
{
	jobject background = call_static_object(env, "android/app/Activity", "startingWindowBackground", "(Ljava/lang/String;Ljava/lang/String;)Landroid/graphics/drawable/Drawable;", activity_class, uri);
	if (!background)
		return;
	jclass drawable = find_class(env, "android/graphics/drawable/Drawable");
	int width = backend.host->width, height = backend.host->height;
	env->CallVoidMethod(background, env->GetMethodID(drawable, "setBounds", "(IIII)V"), 0, 0, width, height);
	SkCanvas *canvas = backend.surface->getCanvas();
	canvas->clear(SK_ColorBLACK);
	SkPictureRecorder recorder;
	jobject java_canvas = new_java_canvas(env, recorder.beginRecording(width, height));
	env->CallVoidMethod(background, env->GetMethodID(drawable, "draw", "(Landroid/graphics/Canvas;)V"), java_canvas);
	check(env, "Drawable.draw");
	env->DeleteLocalRef(java_canvas);
	env->DeleteLocalRef(background);
	backend.starting_window = recorder.finishRecordingAsPicture();
	canvas->drawPicture(backend.starting_window);
	backend.gr->flushAndSubmit();
	backend.host->swap(backend.host->ctx);
	LOG("starting window drawn");
}

static bool muted = false;
bool audio_muted() { return muted; }

// The TV language as "de-DE".
static std::string tizen_language_tag()
{
	char tag[64];
	return atltv_language_tag(tag, sizeof tag) < sizeof tag ? tag : "";
}

// The extras are "key=value" pairs separated by ";", like the "-e" option of the ATL launcher.
static void put_string_extras(JNIEnv *env, jobject intent, const std::string &extras)
{
	if (extras.empty())
		return;
	jmethodID put = env->GetMethodID(env->GetObjectClass(intent), "putExtra", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;");
	for (size_t start = 0; start < extras.size();) {
		size_t end = extras.find(';', start);
		if (end == std::string::npos)
			end = extras.size();
		std::string pair = extras.substr(start, end - start);
		if (size_t equals = pair.find('='); equals != std::string::npos) {
			jstring key = env->NewStringUTF(pair.substr(0, equals).c_str());
			jstring value = env->NewStringUTF(pair.substr(equals + 1).c_str());
			env->DeleteLocalRef(env->CallObjectMethod(intent, put, key, value));
			env->DeleteLocalRef(key);
			env->DeleteLocalRef(value);
		}
		start = end + 1;
	}
	check(env, "Intent.putExtra");
}

// atltv.instrument=<class> or <package>/<class> starts the instrumentation, as "--instrument" of the ATL launcher does. The extras are its arguments.
static void start_instrumentation(JNIEnv *env, const std::string &name, const std::string &extras)
{
	jclass intent_cls = find_class(env, "android/content/Intent");
	jobject intent = env->NewObject(intent_cls, env->GetMethodID(intent_cls, "<init>", "()V"));
	put_string_extras(env, intent, extras);
	jstring class_name = env->NewStringUTF(name.c_str());
	jclass launcher = find_class(env, "android/app/InstrumentationLauncher");
	env->CallStaticVoidMethod(launcher, env->GetStaticMethodID(launcher, "launch", "(Ljava/lang/String;Landroid/content/Intent;)V"), class_name, intent);
	check_uncaught(env, "InstrumentationLauncher.launch");
	env->DeleteLocalRef(class_name);
	env->DeleteLocalRef(intent);
}

// The main executable of ATL sets this for the bionic linker of bionic-translation, which crashes in dlopen without it.
static std::string font_dir;

// The rest of a path in the folder, or null. The folder itself gives "" or "/".
static const char *in_folder(const char *path, const char *folder)
{
	size_t size = strlen(folder);
	return !strncmp(path, folder, size) && (!path[size] || path[size] == '/') ? path + size : nullptr;
}

// Native code of apps, such as Skia in Cobalt, opens the Android fonts and their list in /system; ATL has them in its font folder.
// GnuTLS in VLC reads the CA certificates in /system, and ATL has them beside its font folder.
static bool override_system_path(char **path)
{
	static const char fonts[] = "/system/fonts/";
	std::string real;
	// Android has links to Roboto with these names, but a TPK stores each link as a full copy.
	if (!strcmp(*path, "/system/fonts/DroidSans.ttf") || !strcmp(*path, "/system/fonts/DroidSans-Bold.ttf"))
		real = font_dir + "Roboto-Regular.ttf";
	else if (!strncmp(*path, fonts, sizeof(fonts) - 1))
		real = font_dir + (*path + sizeof(fonts) - 1);
	else if (!strcmp(*path, "/system/etc/fonts.xml"))
		real = font_dir + "fonts.xml";
	else if (const char *rest = in_folder(*path, "/system/etc/security/cacerts"); rest)
		real = font_dir + "../etc/security/cacerts" + rest;
	else
		return false;
	// libc_bio frees the new path with free.
	char *copy = strdup(real.c_str());
	if (!copy)
		return false;
	*path = copy;
	return true;
}

static void init_bionic_linker(const char *fonts)
{
	if (auto **r_debug_ptr = static_cast<r_debug **>(dlsym(RTLD_DEFAULT, "_r_debug_ptr")); r_debug_ptr && !*r_debug_ptr)
		*r_debug_ptr = &_r_debug;
	using set_overrides = void(bool (*)(char **));
	// libdl_bio loads libc_bio only for the first library of the app, so the backend loads it before.
	void *libc = dlopen("libc_bio.so.0", RTLD_NOW | RTLD_GLOBAL);
	auto *set = libc ? reinterpret_cast<set_overrides *>(dlsym(libc, "libc_bio_set_apply_path_overrides_func")) : nullptr;
	if (fonts && *fonts && set) {
		font_dir = std::string(fonts) + "/";
		set(override_system_path);
	} else {
		LOG("bionic: no path overrides, so native code does not find the fonts in /system");
	}
}

static struct {
	int64_t start_us = -1, stop_us = -1;
	bool running = false;
} trace;

// atltv.trace=<start ms>,<length ms> samples all Java threads every 1 ms into trace.bin of the data folder.
void update_method_trace(JNIEnv *env)
{
	int64_t now = now_us();
	if (trace.start_us < 0 || now < trace.start_us)
		return;
	jclass debug = find_class(env, "dalvik/system/VMDebug");
	if (!trace.running) {
		trace.running = true;
		jstring path = env->NewStringUTF((backend.data_dir + "trace.bin").c_str());
		env->CallStaticVoidMethod(debug, env->GetStaticMethodID(debug, "startMethodTracing", "(Ljava/lang/String;IIZI)V"), path, 64 << 20, 0, JNI_TRUE, 1000);
		check(env, "VMDebug.startMethodTracing");
		env->DeleteLocalRef(path);
		LOG("method trace: started");
	} else if (now >= trace.stop_us) {
		env->CallStaticVoidMethod(debug, env->GetStaticMethodID(debug, "stopMethodTracing", "()V"));
		check(env, "VMDebug.stopMethodTracing");
		trace.start_us = -1;
		LOG("method trace: stopped");
	}
}

// Android kills the app process, so apps leave idle pool threads that are not daemons.
// DestroyJavaVM waits for these threads, so the shutdown ends them as Java code would.
static void end_app_threads(JNIEnv *env)
{
	jobject map = call_static_object(env, "java/lang/Thread", "getAllStackTraces", "()Ljava/util/Map;");
	if (!map)
		return;
	jobject keys = env->CallObjectMethod(map, env->GetMethodID(env->GetObjectClass(map), "keySet", "()Ljava/util/Set;"));
	auto array = (jobjectArray)env->CallObjectMethod(keys, env->GetMethodID(env->GetObjectClass(keys), "toArray", "()[Ljava/lang/Object;"));
	jclass thread = env->FindClass("java/lang/Thread");
	jclass worker = env->FindClass("java/util/concurrent/ThreadPoolExecutor$Worker");
	jclass handler_thread = env->FindClass("android/os/HandlerThread");
	jmethodID is_daemon = env->GetMethodID(thread, "isDaemon", "()Z");
	jmethodID get_name = env->GetMethodID(thread, "getName", "()Ljava/lang/String;");
	jmethodID interrupt = env->GetMethodID(thread, "interrupt", "()V");
	jfieldID target = env->GetFieldID(thread, "target", "Ljava/lang/Runnable;");
	jfieldID executor = env->GetFieldID(worker, "this$0", "Ljava/util/concurrent/ThreadPoolExecutor;");
	jmethodID shutdown_now = env->GetMethodID(env->FindClass("java/util/concurrent/ThreadPoolExecutor"), "shutdownNow", "()Ljava/util/List;");
	jmethodID quit = env->GetMethodID(handler_thread, "quit", "()Z");
	env->ExceptionClear();
	jobject current = call_static_object(env, "java/lang/Thread", "currentThread", "()Ljava/lang/Thread;");
	for (jsize i = 0; i < env->GetArrayLength(array); i++) {
		jobject t = env->GetObjectArrayElement(array, i);
		if (env->IsSameObject(t, current) || env->CallBooleanMethod(t, is_daemon)) {
			env->DeleteLocalRef(t);
			continue;
		}
		jobject runnable = target ? env->GetObjectField(t, target) : nullptr;
		const char *how = "interrupt";
		if (runnable && executor && env->IsInstanceOf(runnable, worker)) {
			jobject pool = env->GetObjectField(runnable, executor);
			env->DeleteLocalRef(env->CallObjectMethod(pool, shutdown_now));
			env->DeleteLocalRef(pool);
			how = "pool shutdown";
		} else if (quit && env->IsInstanceOf(t, handler_thread)) {
			env->CallBooleanMethod(t, quit);
			how = "looper quit";
		} else {
			env->CallVoidMethod(t, interrupt);
		}
		check(env, "end_app_threads");
		auto name = (jstring)env->CallObjectMethod(t, get_name);
		const char *chars = env->GetStringUTFChars(name, nullptr);
		LOG("shutdown: thread %s: %s", chars, how);
		env->ReleaseStringUTFChars(name, chars);
		env->DeleteLocalRef(name);
		if (runnable)
			env->DeleteLocalRef(runnable);
		env->DeleteLocalRef(t);
	}
	env->DeleteLocalRef(current);
	env->DeleteLocalRef(array);
	env->DeleteLocalRef(keys);
	env->DeleteLocalRef(map);
}

// An app thread that blocks in a network read does not end on an interrupt, and DestroyJavaVM then waits for it.
// The shutdown of the socket ends the read with the end of the stream.
static void shut_down_network_sockets()
{
	DIR *dir = opendir("/proc/self/fd");
	if (!dir)
		return;
	int count = 0;
	while (dirent *entry = readdir(dir)) {
		int fd = atoi(entry->d_name);
		sockaddr_storage address{};
		socklen_t length = sizeof(address);
		if (fd <= 2 || fd == dirfd(dir) || getsockname(fd, (sockaddr *)&address, &length) != 0)
			continue;
		if ((address.ss_family == AF_INET || address.ss_family == AF_INET6) && shutdown(fd, SHUT_RDWR) == 0)
			count++;
	}
	closedir(dir);
	LOG("shutdown: %d network sockets shut down", count);
}

// Registered before the app loads its libraries, so it runs after their exit handlers and before the global destructors of the backend.
std::atomic<bool> native_exit_called{false};

static void stop_main_thread_at_exit(int status, void *)
{
	bool main = on_main_thread();
	if (!main || native_exit_called) {
		if (!main && backend.looping) {
			backend.exiting = true;
			wake();
			for (int i = 0; i < 50 && !backend.parked; i++)
				usleep(10000);
		}
		// The exit handlers of the host libraries can wait for the main thread, which can wait in a glue callback for this thread.
		std::thread([status] {
			std::this_thread::sleep_for(std::chrono::seconds(3));
			fflush(nullptr);
			_exit(status);
		}).detach();
	}
	fflush(nullptr);
}

namespace {

const atltv_backend backend_calls = {
	media_log,
	media_data_dir,
	media_surface,
	media_composite,
	media_started,
	media_muted,
	web_load_changed,
	web_invalidate,
	web_unhandled_key,
	web_port_message,
	web_received_error,
	web_should_override,
	web_result,
	web_release,
	web_progress,
	web_history,
	web_text_found,
	web_download,
	speech_event,
	audio_devices_changed,
	voice_guide_changed,
	notification_event,
	apps_changed,
	home_requested,
	message_shown,
	inputs_changed,
	display_changed,
	drm_event,
	intent_received,
	low_memory,
	storages_changed,
};

// The backend gives the table when it is loaded, so it is there before the first call into the host.
__attribute__((constructor)) void give_backend_calls() { atltv_set_backend(&backend_calls); }

}

extern "C" int atltv_main(JNIEnv *env, atltv_host *host)
{
	backend.start_us = now_us();
	init_bionic_linker(host->font_dir);
	env->GetJavaVM(&backend.vm);
	backend.host = host;
	backend.main_thread = pthread_self();
	on_exit(stop_main_thread_at_exit, nullptr);
	backend.wake_fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
	backend.data_dir = std::string(host->data_dir) + "/";
	// Conscrypt loads the CA certificates from $ANDROID_ROOT/etc/security/cacerts.
	std::string atl_dir = backend.data_dir + "../atl";
	if (access((atl_dir + "/etc/security/cacerts").c_str(), F_OK) == 0)
		setenv("ANDROID_ROOT", atl_dir.c_str(), 0);
	// The built-in fontconfig configuration of libass reads $XDG_DATA_HOME/fonts, and the TV has no /system/fonts.
	setenv("XDG_DATA_HOME", atl_dir.c_str(), 0);
	// PackageManager.hasSystemFeature reports FEATURE_LEANBACK and FEATURE_TELEVISION only with this variable.
	setenv("ATL_IS_TELEVISION", "1", 1);
	// An Android app process has no HOME; Kodi keeps an inherited HOME and writes to /root. ART then finds its cache through XDG_CACHE_HOME.
	if (const char *home = getenv("HOME")) {
		setenv("XDG_CACHE_HOME", (std::string(home) + "/.cache").c_str(), 0);
		unsetenv("HOME");
	}
	host->input = {nullptr, on_key, on_touch, nullptr, nullptr, nullptr};
	input_start(host);
	host->visibility = on_host_visibility;

	muted = system_property(env, "atltv.mute") == "true";
	if (muted)
		LOG("audio: muted");
	if (std::string level = system_property(env, "atltv.native_log"); !level.empty())
		native_log_priority = atoi(level.c_str());
	if (std::string tag = tizen_language_tag(); system_property(env, "atltv.locale").empty() && !tag.empty()) {
		jstring key = env->NewStringUTF("atltv.locale"), value = env->NewStringUTF(tag.c_str());
		env->DeleteLocalRef(call_static_object(env, "java/lang/System", "setProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", key, value));
		env->DeleteLocalRef(key);
		env->DeleteLocalRef(value);
		LOG("locale: %s from the Tizen language", tag.c_str());
	}

	if (!init_gl())
		return 1;
	native_gl_init();

	// Android verifies RSA keys with Conscrypt, which has no primality test of the modulus. The BouncyCastle test costs up to 1.1 s for the APK certificate at each start. The jarjar rule of the boot jar also renames the property.
	jstring mr_key = env->NewStringUTF("com.android.org.bouncycastle.rsa.max_mr_tests"), mr_value = env->NewStringUTF("0");
	env->DeleteLocalRef(call_static_object(env, "java/lang/System", "setProperty", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", mr_key, mr_value));
	env->DeleteLocalRef(mr_key);
	env->DeleteLocalRef(mr_value);
	if (std::string at = system_property(env, "atltv.trace"); !at.empty()) {
		trace.start_us = now_us() + atol(at.c_str()) * 1000;
		trace.stop_us = trace.start_us + atol(at.substr(at.find(',') + 1).c_str()) * 1000;
	}
	update_method_trace(env);

	jclass view = find_class(env, "android/view/View");
	jmethodID get_loader = env->GetMethodID(find_class(env, "java/lang/Class"), "getClassLoader", "()Ljava/lang/ClassLoader;");
	jobject loader = env->CallObjectMethod(view, get_loader);
	// Runtime.loadLibrary0 knows the boot class loader only as null.
	if (env->IsSameObject(loader, env->CallObjectMethod(find_class(env, "java/lang/Object"), get_loader)))
		loader = nullptr;
	jobject runtime = call_static_object(env, "java/lang/Runtime", "getRuntime", "()Ljava/lang/Runtime;");
	jstring name = env->NewStringUTF("translation_layer_main");
	env->CallVoidMethod(runtime, env->GetMethodID(find_class(env, "java/lang/Runtime"), "loadLibrary0", "(Ljava/lang/ClassLoader;Ljava/lang/String;)V"), loader, name);
	check(env, "Runtime.loadLibrary0");
	register_natives(env);

	call_static_void(env, "android/os/Looper", "prepareMainLooper", "()V");
	std::string uri = system_property(env, "atltv.uri");
	jstring uri_string = uri.empty() ? nullptr : env->NewStringUTF(uri.c_str());
	std::string activity_class = system_property(env, "atltv.activity");
	jstring class_string = activity_class.empty() ? nullptr : env->NewStringUTF(activity_class.c_str());
	std::string instrumentation = system_property(env, "atltv.instrument");
	backend.instrumented = !instrumentation.empty();
	if (!backend.instrumented)
		draw_starting_window(env, class_string, uri_string);

	jobject application = call_static_object(env, "android/app/ContextImpl", "createApplication", "()Landroid/app/Application;");
	jclass provider = find_class(env, "android/atl/AtlContentProviders");
	env->CallStaticVoidMethod(provider, env->GetStaticMethodID(provider, "createContentProviders", "()V"));
	check_uncaught(env, "AtlContentProviders.createContentProviders");
	if (!instrumentation.empty())
		start_instrumentation(env, instrumentation, system_property(env, "atltv.extras"));
	if (application) {
		env->CallVoidMethod(application, env->GetMethodID(find_class(env, "android/app/Application"), "performCreate", "()V"));
		check_uncaught(env, "Application.performCreate");
	}
	jclass activity_cls = find_class(env, "android/app/Activity");
	jobject intent = nullptr;
	if (instrumentation.empty()) {
		intent = env->CallStaticObjectMethod(activity_cls, env->GetStaticMethodID(activity_cls, "createMainIntent", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;"), class_string, uri_string);
		check_uncaught(env, "Activity.createMainIntent");
		if (!intent) {
			LOG("no main activity");
			return 1;
		}
		put_string_extras(env, intent, system_property(env, "atltv.extras"));
	}
	std::string captures = system_property(env, "atltv.capture");
	for (size_t at = 0; at < captures.size(); at = captures.find(',', at) == std::string::npos ? captures.size() : captures.find(',', at) + 1)
		if (system_property(env, "atltv.capture_from") == "playback")
			capture_after_start_ms.push_back(atol(captures.c_str() + at));
		else
			capture_at.push_back(backend.start_us + atol(captures.c_str() + at) * 1000);
	update_method_trace(env);
	if (intent) {
		env->CallStaticVoidMethod(activity_cls, env->GetStaticMethodID(activity_cls, "startMainActivity", "(Landroid/content/Intent;)V"), intent);
		check_uncaught(env, "Activity.startMainActivity");
		env->DeleteLocalRef(intent);
	}

	backend.looping = true;
	jclass looper = find_class(env, "android/os/Looper");
	env->CallStaticVoidMethod(looper, env->GetStaticMethodID(looper, "loop", "()V"));
	check_uncaught(env, "Looper.loop");
	backend.looping = false;
	// ewk_shutdown crashes the engine, and the core dump then holds the process for 20 to 30 s.
	if (atltv_webview_used()) {
		LOG("shutdown: the WebView engine is loaded, so the host ends the process now");
		return 0;
	}
	native_gl_main_thread();
	if (native_gl_active())
		backend.gr->abandonContext();
	else
		backend.gr->releaseResourcesAndAbandonContext();
	backend.surface.reset();
	backend.gr.reset();
	call_static_void(env, "com/android/internal/os/RuntimeInit", "startExit", "()V");
	end_app_threads(env);
	shut_down_network_sockets();
	return 0;
}
