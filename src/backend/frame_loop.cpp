#include "host_loop.h"

#include <poll.h>
#include <unistd.h>

#include <algorithm>
#include <thread>

#include <utils/Looper.h>

#include "backend_state.h"
#include "hwui/host.h"
#include "renderthread/RenderThread.h"
#include "surface/surface.h"
#include "surface/vsync.h"
#include "host.h"

using android::Looper;
using android::sp;
using android::uirenderer::renderthread::RenderThread;

Backend backend;

namespace {

constexpr int64_t ms = 1000000;
constexpr int64_t idle_poll = 100 * ms;
// All work for a hidden window wakes the loop. Only the checks of the host for the log size and new devices need a time.
constexpr int64_t hidden_poll = 10000 * ms;
// The host makes the repeats of a held key in its dispatch, so the loop must wake in time for them.
constexpr int64_t held_key_poll = 10 * ms;
// MessageQueue polls before each message. In this time after a host part, such a poll reads the looper only.
constexpr int64_t short_poll_time = 2 * ms;
constexpr int64_t quit_delay_us = 500000;
constexpr int64_t frame_log_interval_us = 5000000;
// Work before a wait of this length does not delay the next frame.
constexpr int64_t long_wait_us = 20000;

std::atomic<bool> woken{false};
int64_t last_host_part;
int dispatching, composing;
// The time without work since the later of the last frame and the last long wait.
int64_t idle_us, long_wait_end_us;

struct Scope {
	int &depth;
	explicit Scope(int &depth) : depth(depth) { depth++; }
	~Scope() { depth--; }
};

void run_tasks(JNIEnv *env)
{
	std::vector<std::function<void(JNIEnv *)>> tasks;
	{
		std::lock_guard lock(backend.tasks_lock);
		tasks.swap(backend.tasks);
	}
	for (auto task = tasks.begin(); task != tasks.end(); ++task) {
		(*task)(env);
		// The exception leaves the main loop, and the other tasks run when the app loops again.
		if (env->ExceptionCheck()) {
			std::lock_guard lock(backend.tasks_lock);
			backend.tasks.insert(backend.tasks.begin(), std::make_move_iterator(task + 1), std::make_move_iterator(tasks.end()));
			wake();
			return;
		}
	}
}

void drain(int fd)
{
	uint64_t value;
	while (read(fd, &value, sizeof(value)) > 0) {
	}
}

void log_frame(int64_t start, int64_t drawn, int64_t submitted, int64_t swapping, int64_t swapped, int64_t end)
{
	auto &stats = backend.stats;
	stats.frames++;
	stats.draw_us += drawn - start;
	stats.gpu_us += end - drawn;
	if (!stats.start_us)
		stats.start_us = end;
	int64_t interval = stats.last_us ? end - stats.last_us : 0;
	int64_t since = std::max(stats.last_us ? stats.last_us : start, long_wait_end_us);
	if (int64_t work = end - since - idle_us; work > 50000)
		LOG("slow frame: %.1f ms of work, before the composite %.1f, composite %.1f, GPU %.1f, submit %.1f, swap %.1f",
		    work / 1e3, (start - since - idle_us) / 1e3, (drawn - start) / 1e3, (end - drawn) / 1e3,
		    (submitted - drawn) / 1e3, (swapped - swapping) / 1e3);
	idle_us = 0;
	// Frames closer than 100 ms belong to an animation; the rest follow idle time.
	if (interval > 0 && interval < 100000) {
		stats.busy_frames++;
		stats.busy_us += interval;
		stats.busy_max_us = std::max(stats.busy_max_us, interval);
	}
	stats.last_us = end;
	if (end - stats.start_us < frame_log_interval_us)
		return;
	LOG("%.1f fps, %.1f fps in animations (%d frames, longest %.1f ms), mean ms: composite %.1f, GPU %.1f", stats.frames * 1e6 / (end - stats.start_us),
	    stats.busy_us ? stats.busy_frames * 1e6 / stats.busy_us : 0.0, stats.busy_frames, stats.busy_max_us / 1e3, stats.draw_us / 1e3 / stats.frames, stats.gpu_us / 1e3 / stats.frames);
	stats = {};
	stats.start_us = stats.last_us = end;
}

void draw_frame(JNIEnv *env)
{
	Scope scope(composing);
	int width = backend.host->width, height = backend.host->height;
	int64_t start = now_us();
	if (!surface::composite(backend.surface->getCanvas(), width, height, atltv_media_active()))
		return;
	int64_t drawn = now_us();
	backend.gr->flushAndSubmit();
	int64_t submitted = now_us();
	write_capture(width, height);
	int64_t swapping = now_us();
	backend.host->swap(backend.host->ctx);
	int64_t swapped = now_us();
	surface::vsync_swapped();
	if (static bool app_frame; backend.app_shown && !std::exchange(app_frame, true)) {
		LOG("first app frame");
		// The start of GStreamer loads libraries, and the loader lock then stops the main thread. So it waits for the end of the start.
		std::thread(atltv_media_prewarm).detach();
		webview_prewarm(env);
	}
	log_frame(start, drawn, submitted, swapping, swapped, now_us());
}

bool composite_due() { return surface::composite_wanted() && !composing && !native_gl_active(); }

int64_t poll_time(int timeout_ms)
{
	if (composite_due() || woken)
		return 0;
	int64_t now = surface::now_ns(), wait = input_key_held() ? held_key_poll : backend.hidden ? hidden_poll : idle_poll;
	if (timeout_ms >= 0)
		wait = std::min(wait, timeout_ms * ms);
	auto limit = [&](int64_t time) {
		if (time >= 0)
			wait = std::clamp<int64_t>(time - now, 0, wait);
	};
	limit(surface::vsync_deadline());
	if (RenderThread::hasInstance())
		limit(RenderThread::getInstance().queue().nextWakeup());
	if (!capture_at.empty())
		limit(capture_at.front() * 1000);
	if (backend.quit_at_us >= 0)
		limit(backend.quit_at_us * 1000);
	return wait;
}

bool activity_can_start(JNIEnv *env)
{
	jclass supervisor = find_class(env, "android/app/ActivityTaskSupervisor");
	bool result = env->CallStaticBooleanMethod(supervisor, env->GetStaticMethodID(supervisor, "canActivityStart", "()Z"));
	check(env, "ActivityTaskSupervisor.canActivityStart");
	return result;
}

void check_quit_when_idle(JNIEnv *env)
{
	if (backend.quit_at_us < 0)
		return;
	int64_t now = now_us();
	if (backend.has_activity)
		backend.quit_at_us = -1;
	else if (now < backend.quit_at_us)
		return;
	else if (activity_can_start(env))
		backend.quit_at_us = now + quit_delay_us;
	else
		backend.quit = true;
}

// An app thread that calls exit() stops the main thread here before the global destructors run.
void park_if_exiting()
{
	if (!backend.exiting)
		return;
	backend.parked = true;
	for (;;)
		pause();
}

void close_app(JNIEnv *env)
{
	backend.closing = true;
	LOG("closing the activities");
	if (int swaps = native_gl_swaps())
		LOG("EGL: the app swapped %d frames", swaps);
	call_static_void(env, "android/app/QueuedWork", "startQuit", "()V");
	call_static_void(env, "android/app/ActivityThread", "closeAllActivities", "()V");
	call_static_void(env, "android/app/QueuedWork", "waitToFinish", "()V");
	jclass queue_cls = find_class(env, "android/os/MessageQueue");
	jobject looper = call_static_object(env, "android/os/Looper", "getMainLooper", "()Landroid/os/Looper;");
	jobject queue = object_field(env, looper, "mQueue", "Landroid/os/MessageQueue;");
	env->SetBooleanField(queue, env->GetFieldID(queue_cls, "mQuitAllowed", "Z"), JNI_TRUE);
	env->CallVoidMethod(queue, env->GetMethodID(queue_cls, "quit", "(Z)V"), JNI_FALSE);
	check(env, "MessageQueue.quit");
}

void run_host(JNIEnv *env, Looper *looper, int timeout_ms)
{
	atltv_host *host = backend.host;
	// A host callback can nest a loop inside the host dispatch, which is not reentrant.
	bool with_host = !dispatching;
	park_if_exiting();
	if (with_host)
		host->prepare(host->ctx);
	pollfd fds[3] = {{backend.wake_fd, POLLIN, 0}, {looper->getEpollFd(), POLLIN, 0}, {host->fd, POLLIN, 0}};
	int64_t wait = poll_time(timeout_ms);
	timespec time{time_t(wait / 1000000000), long(wait % 1000000000)};
	int64_t sleep_start = now_us();
	watchdog_idle();
	ppoll(fds, with_host ? 3 : 2, &time, nullptr);
	watchdog_busy();
	if (int64_t woken_us = now_us(); woken_us - sleep_start < long_wait_us) {
		idle_us += woken_us - sleep_start;
	} else {
		idle_us = 0;
		long_wait_end_us = woken_us;
	}
	woken = false;
	drain(backend.wake_fd);
	if (with_host) {
		Scope scope(dispatching);
		host->dispatch(host->ctx, fds[2].revents & POLLIN);
	}
	// The dispatch ends the Wayland read of the prepare, which would stop the EGL thread during the exit.
	park_if_exiting();
	if (env->ExceptionCheck())
		return;
	looper->pollOnce(0);
	if (env->ExceptionCheck())
		return;
	run_tasks(env);
	park_if_exiting();
	if (env->ExceptionCheck())
		return;
	if (RenderThread::hasInstance())
		RenderThread::getInstance().queue().process();
	surface::vsync_dispatch(env);
	if (env->ExceptionCheck())
		return;
	if (!composing)
		native_gl_main_thread();
	arm_captures_after_start();
	if (!capture_at.empty() && now_us() >= capture_at.front())
		atl::request_composite();
	park_if_exiting();
	if (composite_due())
		draw_frame(env);
	else if (surface::composite_wanted() && !composing)
		surface::skip_composite();
	check_quit_when_idle(env);
	update_method_trace(env);
	last_host_part = surface::now_ns();
	if (!dispatching && !composing && !backend.closing && (backend.quit || host->should_quit(host->ctx)))
		close_app(env);
}

}

namespace atl {

bool poll_host(JNIEnv *env, int timeout_ms)
{
	if (!on_main_thread() || !backend.gr)
		return false;
	sp<Looper> looper = Looper::getForThread();
	if (backend.closing)
		return false;
	int64_t now = surface::now_ns(), vsync = surface::vsync_deadline();
	if (timeout_ms == 0 && now - last_host_part < short_poll_time && !woken && !composite_due() && (vsync < 0 || vsync > now))
		looper->pollOnce(0);
	else
		run_host(env, looper.get(), timeout_ms);
	return true;
}

}

void wake()
{
	if (woken.exchange(true) || on_main_thread())
		return;
	uint64_t one = 1;
	if (write(backend.wake_fd, &one, sizeof(one)) < 0)
		return;
}

int64_t now_us()
{
	timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (int64_t)ts.tv_sec * 1000000 + ts.tv_nsec / 1000;
}

atltv_host *backend_host() { return backend.host; }

void request_quit()
{
	backend.quit = true;
	wake();
}

void run_on_main(std::function<void(JNIEnv *)> task)
{
	{
		std::lock_guard lock(backend.tasks_lock);
		backend.tasks.push_back(std::move(task));
	}
	wake();
}

bool on_main_thread() { return pthread_equal(pthread_self(), backend.main_thread); }

// An activity often finishes before the activity that it starts is created, so an empty stack ends the app only when it stays empty.
void request_quit_when_idle() { backend.quit_at_us = now_us() + quit_delay_us; }

const char *app_data_dir() { return backend.data_dir.c_str(); }
