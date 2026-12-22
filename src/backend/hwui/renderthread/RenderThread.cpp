#include "RenderThread.h"

#include "DeviceInfo.h"
#include "Properties.h"
#include "host.h"

namespace android {
namespace uirenderer {
namespace renderthread {

static bool has_instance;

bool RenderQueue::isCurrent() { return atl::on_render_thread(); }

void RenderQueue::post(std::function<void()> work)
{
	if (isCurrent())
		work();
	else
		postAt(0, std::move(work));
}

void RenderQueue::postAt(nsecs_t time, std::function<void()> work)
{
	{
		std::lock_guard lock(mLock);
		auto at = std::find_if(mItems.begin(), mItems.end(), [time](const Item &item) { return item.time > time; });
		mItems.insert(at, Item{time, std::move(work)});
	}
	atl::wake_render_thread();
}

void RenderQueue::process()
{
	std::vector<Item> due;
	{
		std::lock_guard lock(mLock);
		nsecs_t now = systemTime(SYSTEM_TIME_MONOTONIC);
		auto end = std::find_if(mItems.begin(), mItems.end(), [now](const Item &item) { return item.time > now; });
		due.assign(std::make_move_iterator(mItems.begin()), std::make_move_iterator(end));
		mItems.erase(mItems.begin(), end);
	}
	for (Item &item : due)
		item.work();
}

nsecs_t RenderQueue::nextWakeup()
{
	std::lock_guard lock(mLock);
	return mItems.empty() ? -1 : mItems.front().time;
}

RenderThread::RenderThread() : mRenderState(*this)
{
	Properties::load();
	mTimeLord.setFrameInterval(DeviceInfo::getVsyncPeriod());
}

RenderThread &RenderThread::getInstance()
{
	// Never destroyed, as on Android: app threads can still use it during the exit.
	static RenderThread *instance = new RenderThread;
	has_instance = true;
	return *instance;
}

bool RenderThread::hasInstance() { return has_instance; }
bool RenderThread::isCurrent() { return atl::on_render_thread(); }

void RenderThread::postFrameCallback(IFrameCallback *callback)
{
	mFrameCallbacks.insert(callback);
	atl::wake_render_thread();
}

bool RenderThread::removeFrameCallback(IFrameCallback *callback) { return mFrameCallbacks.erase(callback); }

void RenderThread::dispatchFrameCallbacks(nsecs_t vsync)
{
	mTimeLord.vsyncReceived(vsync, vsync, -1, INT64_MAX, mTimeLord.frameIntervalNanos());
	std::set<IFrameCallback *> callbacks;
	callbacks.swap(mFrameCallbacks);
	for (IFrameCallback *callback : callbacks)
		callback->doFrame();
}

sk_sp<GrDirectContext> RenderThread::requireGrContext()
{
	if (!mGrContext) {
		mGrContext = atl::gr_context();
		mCacheManager.reset(mGrContext);
		if (mGrContext)
			DeviceInfo::setMaxTextureSize(mGrContext->maxRenderTargetSize());
	}
	return mGrContext;
}

}
}
}
