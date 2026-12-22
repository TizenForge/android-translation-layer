#include <sys/timerfd.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <mutex>
#include <vector>

#include <android/choreographer.h>
#include <utils/Looper.h>

#include "backend.h"
#include "surface/surface.h"
#include "surface/vsync.h"

// The choreographer of a thread. A timer on its looper gives the vsync.
struct AChoreographer {
	struct Frame {
		AChoreographer_frameCallback callback;
		AChoreographer_frameCallback64 callback64;
		void *data;
		int64_t due;
	};
	struct RefreshRate {
		AChoreographer_refreshRateCallback callback;
		void *data;
		bool sent;
	};

	std::mutex mutex;
	android::sp<android::Looper> looper;
	int timer;
	std::vector<Frame> frames;
	std::vector<RefreshRate> rates;

	explicit AChoreographer(android::sp<android::Looper> looper) : looper(std::move(looper)), timer(timerfd_create(CLOCK_MONOTONIC, TFD_NONBLOCK | TFD_CLOEXEC))
	{
		this->looper->addFd(timer, 0, android::Looper::EVENT_INPUT, on_timer, this);
	}

	~AChoreographer()
	{
		looper->removeFd(timer);
		close(timer);
	}

	void post(Frame frame)
	{
		std::lock_guard guard(mutex);
		frames.push_back(frame);
		schedule();
	}

	void schedule()
	{
		bool rate_waits = std::any_of(rates.begin(), rates.end(), [](const RefreshRate &rate) { return !rate.sent; });
		if (frames.empty() && !rate_waits)
			return;
		int64_t due = surface::now_ns();
		if (!rate_waits)
			due = std::max(due, std::min_element(frames.begin(), frames.end(), [](const Frame &a, const Frame &b) { return a.due < b.due; })->due);
		int64_t next = (due / surface::frame_interval_ns + 1) * surface::frame_interval_ns;
		itimerspec time{{}, {time_t(next / 1000000000), long(next % 1000000000)}};
		timerfd_settime(timer, TFD_TIMER_ABSTIME, &time, nullptr);
	}

	static int on_timer(int fd, int, void *data)
	{
		uint64_t expired;
		if (read(fd, &expired, sizeof(expired)) < 0)
			return 1;
		static_cast<AChoreographer *>(data)->dispatch();
		return 1;
	}

	void dispatch()
	{
		int64_t now = surface::now_ns();
		std::vector<Frame> due;
		std::vector<RefreshRate> changed;
		{
			std::lock_guard guard(mutex);
			auto later = std::stable_partition(frames.begin(), frames.end(), [now](const Frame &frame) { return frame.due <= now; });
			due.assign(frames.begin(), later);
			frames.erase(frames.begin(), later);
			for (RefreshRate &rate : rates)
				if (!rate.sent) {
					rate.sent = true;
					changed.push_back(rate);
				}
			schedule();
		}
		for (const RefreshRate &rate : changed)
			rate.callback(surface::frame_interval_ns, rate.data);
		for (const Frame &frame : due)
			frame.callback64 ? frame.callback64(now, frame.data) : frame.callback(long(now), frame.data);
	}
};

static int64_t due_after(int64_t ms) { return surface::now_ns() + std::max<int64_t>(ms, 0) * 1000000; }

EXPORT AChoreographer *AChoreographer_getInstance()
{
	static thread_local std::unique_ptr<AChoreographer> instance;
	if (!instance) {
		android::sp<android::Looper> looper = android::Looper::getForThread();
		if (looper == nullptr)
			return nullptr;
		instance = std::make_unique<AChoreographer>(looper);
	}
	return instance.get();
}

EXPORT void AChoreographer_postFrameCallback(AChoreographer *choreographer, AChoreographer_frameCallback callback, void *data) { choreographer->post({callback, nullptr, data, 0}); }

EXPORT void AChoreographer_postFrameCallbackDelayed(AChoreographer *choreographer, AChoreographer_frameCallback callback, void *data, long delay) { choreographer->post({callback, nullptr, data, due_after(delay)}); }

EXPORT void AChoreographer_postFrameCallback64(AChoreographer *choreographer, AChoreographer_frameCallback64 callback, void *data) { choreographer->post({nullptr, callback, data, 0}); }

EXPORT void AChoreographer_postFrameCallbackDelayed64(AChoreographer *choreographer, AChoreographer_frameCallback64 callback, void *data, uint32_t delay) { choreographer->post({nullptr, callback, data, due_after(delay)}); }

EXPORT void AChoreographer_registerRefreshRateCallback(AChoreographer *choreographer, AChoreographer_refreshRateCallback callback, void *data)
{
	std::lock_guard guard(choreographer->mutex);
	for (const AChoreographer::RefreshRate &rate : choreographer->rates)
		if (rate.callback == callback && rate.data == data)
			return;
	choreographer->rates.push_back({callback, data, false});
	choreographer->schedule();
}

EXPORT void AChoreographer_unregisterRefreshRateCallback(AChoreographer *choreographer, AChoreographer_refreshRateCallback callback, void *data)
{
	std::lock_guard guard(choreographer->mutex);
	std::erase_if(choreographer->rates, [&](const AChoreographer::RefreshRate &rate) { return rate.callback == callback && rate.data == data; });
}
