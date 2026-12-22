#pragma once

#include <GrDirectContext.h>
#include <SkBitmap.h>
#include <utils/Timers.h>

#include <functional>
#include <future>
#include <mutex>
#include <set>
#include <vector>

#include "CacheManager.h"
#include "TimeLord.h"
#include "renderstate/RenderState.h"
#include "utils/Macros.h"
#include "utils/TimeUtils.h"

namespace android {

class Bitmap;

namespace uirenderer {
namespace renderthread {

typedef void (*JVMAttachHook)(const char *name);

class IFrameCallback {
public:
	virtual void doFrame() = 0;

protected:
	virtual ~IFrameCallback() {}
};

// Work for the render thread. On the render thread itself the work runs at once.
class RenderQueue {
public:
	void post(std::function<void()> work);
	void postAt(nsecs_t time, std::function<void()> work);
	void postDelayed(nsecs_t delay, std::function<void()> work) { postAt(systemTime(SYSTEM_TIME_MONOTONIC) + delay, std::move(work)); }

	template <class F>
	auto runSync(F &&func) -> decltype(func())
	{
		if (isCurrent())
			return func();
		std::packaged_task<decltype(func())()> task{std::forward<F>(func)};
		post([&task]() { task(); });
		return task.get_future().get();
	}

	void process();
	// The time of the next work, or -1.
	nsecs_t nextWakeup();

private:
	struct Item {
		nsecs_t time;
		std::function<void()> work;
	};

	static bool isCurrent();
	std::mutex mLock;
	std::vector<Item> mItems;
};

// The render thread of Android 12 without a thread: the host loop on the main thread calls processWork and dispatchFrameCallbacks.
class RenderThread {
	PREVENT_COPY_AND_ASSIGN(RenderThread);

public:
	static RenderThread &getInstance();
	static bool hasInstance();
	static bool isCurrent();
	static void setOnStartHook(JVMAttachHook hook) { sOnStartHook = hook; }
	static JVMAttachHook getOnStartHook() { return sOnStartHook; }

	RenderQueue &queue() { return mQueue; }

	void postFrameCallback(IFrameCallback *callback);
	bool removeFrameCallback(IFrameCallback *callback);
	void pushBackFrameCallback(IFrameCallback *callback) {}
	bool hasFrameCallbacks() const { return !mFrameCallbacks.empty(); }
	void dispatchFrameCallbacks(nsecs_t vsync);

	TimeLord &timeLord() { return mTimeLord; }
	RenderState &renderState() { return mRenderState; }
	CacheManager &cacheManager() { return mCacheManager; }
	GrDirectContext *getGrContext() const { return mGrContext.get(); }
	sk_sp<GrDirectContext> requireGrContext();

private:
	RenderThread();

	inline static JVMAttachHook sOnStartHook;

	RenderQueue mQueue;
	std::set<IFrameCallback *> mFrameCallbacks;
	TimeLord mTimeLord;
	RenderState mRenderState;
	CacheManager mCacheManager;
	sk_sp<GrDirectContext> mGrContext;
};

}
}
}
