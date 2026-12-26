#include "surface/vsync.h"

#include <sys/timerfd.h>
#include <unistd.h>

#include <algorithm>
#include <vector>

#include <utils/Looper.h>

#include "backend.h"
#include "backend_state.h"
#include "renderthread/RenderThread.h"
#include "surface/surface.h"

using android::uirenderer::renderthread::RenderThread;
using namespace surface;

namespace {

struct Receiver {
	jobject weak_receiver;
	bool main;
	std::atomic<bool> scheduled{false};
	android::sp<android::Looper> looper;
	int timer = -1;
};

// Main thread only.
std::vector<Receiver *> receivers;
int64_t last_vsync, last_dispatch;
bool swapped;

void send(JNIEnv *env, Receiver *receiver, int64_t vsync)
{
	static jclass cls = find_class(env, "android/view/DisplayEventReceiver");
	static jmethodID dispatch = env->GetMethodID(cls, "dispatchVsync", "(JJIJJJ)V");
	static jmethodID get = env->GetMethodID(find_class(env, "java/lang/ref/Reference"), "get", "()Ljava/lang/Object;");
	static std::atomic<int> count{0};
	jobject object = env->CallObjectMethod(receiver->weak_receiver, get);
	if (!object)
		return;
	int frame = ++count;
	env->CallVoidMethod(object, dispatch, jlong(vsync), jlong(0), jint(frame), jlong(frame), jlong(vsync + 2 * frame_interval_ns), jlong(frame_interval_ns));
	env->DeleteLocalRef(object);
}

// A looper of an app thread has no frame loop, so a timer gives its vsync.
int on_timer(int fd, int, void *data)
{
	uint64_t expired;
	if (read(fd, &expired, sizeof(expired)) < 0)
		return 1;
	auto *receiver = static_cast<Receiver *>(data);
	if (receiver->scheduled.exchange(false))
		send(jni(), receiver, now_ns());
	return 1;
}

bool waiting()
{
	return std::any_of(receivers.begin(), receivers.end(), [](Receiver *receiver) { return receiver->scheduled.load(); }) || (RenderThread::hasInstance() && RenderThread::getInstance().hasFrameCallbacks());
}

}

namespace surface {

void vsync_swapped() { swapped = true; }

/* The swap waits for the display, so a frame starts right after it. Without a swap, the interval limits the rate.
   The 4 ms let a late first frame move to the start of the interval. */
int64_t vsync_deadline()
{
	if (!waiting())
		return -1;
	return last_dispatch + frame_interval_ns - (swapped ? 4000000 : 0);
}

void vsync_dispatch(JNIEnv *env)
{
	int64_t deadline = vsync_deadline(), now = now_ns();
	if (deadline < 0 || now < deadline)
		return;
	swapped = false;
	last_dispatch = now;
	int64_t vsync = last_vsync + (now - last_vsync + 2000000) / frame_interval_ns * frame_interval_ns;
	if (vsync <= last_vsync || vsync > now)
		vsync = now;
	last_vsync = vsync;
	std::vector<Receiver *> due;
	std::copy_if(receivers.begin(), receivers.end(), std::back_inserter(due), [](Receiver *receiver) { return receiver->scheduled.load(); });
	for (Receiver *receiver : due) {
		// The code of an earlier receiver can remove this one.
		if (std::find(receivers.begin(), receivers.end(), receiver) == receivers.end() || !receiver->scheduled.exchange(false))
			continue;
		send(env, receiver, vsync);
		// The exception leaves the main loop, and the other receivers get the next vsync.
		if (env->ExceptionCheck())
			return;
	}
	if (RenderThread::hasInstance())
		RenderThread::getInstance().dispatchFrameCallbacks(vsync);
}

}

#define RECEIVER(ret, name) EXPORT ret Java_android_view_DisplayEventReceiver_##name

RECEIVER(jlong, nativeInit)(JNIEnv *env, jclass, jobject weak_receiver, jobject, jint, jint)
{
	auto *receiver = new Receiver{env->NewGlobalRef(weak_receiver), on_main_thread()};
	if (receiver->main) {
		receivers.push_back(receiver);
		return handle(receiver);
	}
	receiver->looper = android::Looper::getForThread();
	receiver->timer = timerfd_create(CLOCK_MONOTONIC, TFD_NONBLOCK | TFD_CLOEXEC);
	receiver->looper->addFd(receiver->timer, 0, android::Looper::EVENT_INPUT, on_timer, receiver);
	return handle(receiver);
}

RECEIVER(void, nativeDispose)(JNIEnv *env, jclass, jlong value)
{
	auto *receiver = ptr<Receiver>(value);
	if (receiver->main) {
		// Dispose can come from the finalizer thread.
		receiver->scheduled = false;
		run_on_main([receiver](JNIEnv *env) {
			receivers.erase(std::remove(receivers.begin(), receivers.end(), receiver), receivers.end());
			env->DeleteGlobalRef(receiver->weak_receiver);
			delete receiver;
		});
		return;
	}
	receiver->looper->removeFd(receiver->timer);
	close(receiver->timer);
	env->DeleteGlobalRef(receiver->weak_receiver);
	delete receiver;
}

RECEIVER(void, nativeScheduleVsync)(JNIEnv *, jclass, jlong value)
{
	auto *receiver = ptr<Receiver>(value);
	if (receiver->scheduled.exchange(true))
		return;
	if (receiver->main) {
		wake();
		return;
	}
	int64_t next = (now_ns() / frame_interval_ns + 1) * frame_interval_ns;
	itimerspec time{{}, {time_t(next / 1000000000), long(next % 1000000000)}};
	timerfd_settime(receiver->timer, TFD_TIMER_ABSTIME, &time, nullptr);
}
