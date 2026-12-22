/* Copyright (C) 2013 The Android Open Source Project */

#include "RenderProxy.h"

#include <android/native_window.h>
#include <unistd.h>

#include <SkCanvas.h>
#include <SkImage.h>
#include <SkSurface.h>

#include "CanvasContext.h"
#include "DeferredLayerUpdater.h"
#include "DeviceInfo.h"
#include "Properties.h"
#include "Readback.h"
#include "RenderThread.h"
#include "TreeInfo.h"
#include "WebViewFunctorManager.h"
#include "host.h"
#include "pipeline/skia/LayerDrawable.h"
#include "renderstate/RenderState.h"

namespace android {
namespace uirenderer {
namespace renderthread {

RenderProxy::RenderProxy(bool translucent, RenderNode *rootNode, IContextFactory *contextFactory)
    : mRenderThread(RenderThread::getInstance()), mTargetNode(rootNode), mContentDrawBounds(0, 0, 0, 0)
{
	mContext = mRenderThread.queue().runSync([&]() { return CanvasContext::create(mRenderThread, translucent, rootNode, contextFactory); });
}

RenderProxy::~RenderProxy()
{
	// The reference queue thread calls this, and the main thread is the render thread and can wait for the reference queue.
	mRenderThread.queue().post([context = mContext]() { delete context; });
}

bool RenderProxy::loadSystemProperties()
{
	return mRenderThread.queue().runSync([]() { return Properties::load(); });
}

void RenderProxy::setSurface(ANativeWindow *window, bool)
{
	mRenderThread.queue().runSync([&]() { mContext->setSurface(window); });
}

bool RenderProxy::pause()
{
	return mRenderThread.queue().runSync([this]() { return mContext->pauseSurface(); });
}

void RenderProxy::setStopped(bool stopped)
{
	mRenderThread.queue().runSync([&]() { mContext->setStopped(stopped); });
}

void RenderProxy::setLightAlpha(uint8_t ambientShadowAlpha, uint8_t spotShadowAlpha)
{
	mRenderThread.queue().runSync([&]() { mContext->setLightAlpha(ambientShadowAlpha, spotShadowAlpha); });
}

void RenderProxy::setLightGeometry(const Vector3 &lightCenter, float lightRadius)
{
	mRenderThread.queue().runSync([&]() { mContext->setLightGeometry(lightCenter, lightRadius); });
}

void RenderProxy::setOpaque(bool opaque)
{
	mRenderThread.queue().runSync([&]() { mContext->setOpaque(opaque); });
}

int RenderProxy::syncAndDrawFrame()
{
	return mRenderThread.queue().runSync([this]() { return syncAndDraw(); });
}

int RenderProxy::syncAndDraw()
{
	auto field = [this](FrameInfoIndex index) { return mFrameInfo[static_cast<int>(index)]; };
	const int64_t syncQueued = systemTime(SYSTEM_TIME_MONOTONIC);
	int result = SyncResult::OK;
	bool canDraw;
	{
		TreeInfo info(TreeInfo::MODE_FULL, *mContext);
		mRenderThread.timeLord().vsyncReceived(field(FrameInfoIndex::Vsync), field(FrameInfoIndex::IntendedVsync),
		                                       field(FrameInfoIndex::FrameTimelineVsyncId), field(FrameInfoIndex::FrameDeadline),
		                                       field(FrameInfoIndex::FrameInterval));
		const bool ready = mContext->isSurfaceReady() && mRenderThread.requireGrContext();
		mContext->unpinImages();
		for (auto &layer : mLayers)
			layer->apply();
		mLayers.clear();
		mContext->setContentDrawBounds(mContentDrawBounds);
		mContext->prepareTree(info, mFrameInfo, syncQueued, mTargetNode);

		if (!mContext->hasSurface()) {
			result |= SyncResult::LostSurfaceRewardIfFound;
			info.out.canDrawThisFrame = false;
		} else if (!ready) {
			result |= SyncResult::ContextIsStopped;
			info.out.canDrawThisFrame = false;
		}
		if (info.out.hasAnimations && info.out.requiresUiRedraw)
			result |= SyncResult::UIRedrawRequired;
		canDraw = info.out.canDrawThisFrame;
		if (!canDraw)
			result |= SyncResult::FrameDropped;
	}

	if (mFrameCompleteCallback)
		mContext->addFrameCompleteListener(std::exchange(mFrameCompleteCallback, nullptr));
	if (auto callback = std::exchange(mFrameCallback, nullptr))
		callback(mContext->getFrameNumber());

	if (canDraw)
		mContext->draw();
	else if (GrDirectContext *context = mRenderThread.getGrContext())
		context->flushAndSubmit();
	return result;
}

void RenderProxy::destroy()
{
	mRenderThread.queue().runSync([this]() { mContext->destroy(); });
}

void RenderProxy::destroyFunctor(int functor)
{
	RenderThread::getInstance().queue().post([functor]() { WebViewFunctorManager::instance().destroyFunctor(functor); });
}

DeferredLayerUpdater *RenderProxy::createTextureLayer()
{
	return mRenderThread.queue().runSync([this]() { return mContext->createTextureLayer(); });
}

void RenderProxy::buildLayer(RenderNode *node)
{
	mRenderThread.queue().runSync([&]() { mContext->buildLayer(node); });
}

void RenderProxy::pushLayerUpdate(DeferredLayerUpdater *layer)
{
	for (auto &pending : mLayers)
		if (pending.get() == layer)
			return;
	mLayers.emplace_back(layer);
}

void RenderProxy::cancelLayerUpdate(DeferredLayerUpdater *layer)
{
	mLayers.erase(std::remove_if(mLayers.begin(), mLayers.end(), [layer](auto &pending) { return pending.get() == layer; }), mLayers.end());
}

void RenderProxy::detachSurfaceTexture(DeferredLayerUpdater *layer)
{
	mRenderThread.queue().runSync([&]() { layer->detachSurfaceTexture(); });
}

void RenderProxy::destroyHardwareResources()
{
	mRenderThread.queue().runSync([this]() { mContext->destroyHardwareResources(); });
}

void RenderProxy::trimMemory(int level)
{
	if (RenderThread::hasInstance())
		RenderThread::getInstance().queue().post([level]() { CanvasContext::trimMemory(RenderThread::getInstance(), level); });
}

void RenderProxy::purgeCaches()
{
	if (RenderThread::hasInstance())
		RenderThread::getInstance().queue().post([]() { RenderThread::getInstance().cacheManager().trimMemory(CacheManager::TrimMemoryMode::Complete); });
}

void RenderProxy::overrideProperty(const char *name, const char *value)
{
	RenderThread::getInstance().queue().runSync([&]() { Properties::overrideProperty(name, value); });
}

void RenderProxy::fence()
{
	mRenderThread.queue().runSync([]() {});
}

int RenderProxy::maxTextureSize()
{
	static int size = RenderThread::getInstance().queue().runSync([]() {
		RenderThread::getInstance().requireGrContext();
		return DeviceInfo::get()->maxTextureSize();
	});
	return size;
}

void RenderProxy::stopDrawing()
{
	mRenderThread.queue().runSync([this]() { mContext->stopDrawing(); });
}

void RenderProxy::getMemoryUsage(size_t *cpuUsage, size_t *gpuUsage)
{
	if (RenderThread::hasInstance())
		RenderThread::getInstance().queue().runSync([&]() { RenderThread::getInstance().cacheManager().getMemoryUsage(cpuUsage, gpuUsage); });
}

int RenderProxy::getRenderThreadTid() { return getpid(); }

void RenderProxy::addRenderNode(RenderNode *node, bool placeFront)
{
	mRenderThread.queue().runSync([&]() { mContext->addRenderNode(node, placeFront); });
}

void RenderProxy::removeRenderNode(RenderNode *node)
{
	mRenderThread.queue().runSync([&]() { mContext->removeRenderNode(node); });
}

void RenderProxy::drawRenderNode(RenderNode *node)
{
	mRenderThread.queue().runSync([&]() { mContext->prepareAndDraw(node); });
}

void RenderProxy::setPictureCapturedCallback(const std::function<void(sk_sp<SkPicture> &&)> &callback)
{
	mRenderThread.queue().runSync([&]() { mContext->setPictureCapturedCallback(callback); });
}

void RenderProxy::addFrameMetricsObserver(FrameMetricsObserver *observer)
{
	mRenderThread.queue().runSync([&]() { mContext->addFrameMetricsObserver(observer); });
}

void RenderProxy::removeFrameMetricsObserver(FrameMetricsObserver *observer)
{
	mRenderThread.queue().runSync([&]() { mContext->removeFrameMetricsObserver(observer); });
}

void RenderProxy::setForceDark(bool enable)
{
	mRenderThread.queue().runSync([&]() { mContext->setForceDark(enable); });
}

// The GPU scales and converts, as Readback of Android does, then the pixels go to the bitmap.
static CopyResult render_into(SkBitmap *bitmap, const std::function<bool(GrDirectContext *, SkCanvas *)> &draw)
{
	sk_sp<GrDirectContext> context = RenderThread::getInstance().requireGrContext();
	if (!context)
		return CopyResult::UnknownError;
	SkColorType type = bitmap->colorType() == kRGBA_F16_SkColorType ? kRGBA_F16_SkColorType : kN32_SkColorType;
	SkImageInfo info = SkImageInfo::Make(bitmap->width(), bitmap->height(), type, kPremul_SkAlphaType,
	                                     bitmap->refColorSpace() ? bitmap->refColorSpace() : SkColorSpace::MakeSRGB());
	sk_sp<SkSurface> surface = SkSurface::MakeRenderTarget(context.get(), SkBudgeted::kYes, info);
	if (!surface)
		return CopyResult::UnknownError;
	surface->getCanvas()->clear(SK_ColorTRANSPARENT);
	if (!draw(context.get(), surface->getCanvas()))
		return CopyResult::SourceEmpty;
	surface->flushAndSubmit();
	if (!surface->readPixels(*bitmap, 0, 0))
		return CopyResult::DestinationInvalid;
	bitmap->notifyPixelsChanged();
	return CopyResult::Success;
}

bool RenderProxy::copyLayerInto(DeferredLayerUpdater *updater, SkBitmap &bitmap)
{
	return mRenderThread.queue().runSync([&]() {
		if (!mRenderThread.requireGrContext())
			return false;
		updater->apply();
		Layer *layer = updater->backingLayer();
		if (!layer)
			return false;
		const SkRect source = SkRect::MakeIWH(layer->getWidth(), layer->getHeight());
		const SkRect target = SkRect::MakeIWH(bitmap.width(), bitmap.height());
		return render_into(&bitmap, [&](GrDirectContext *context, SkCanvas *canvas) {
			return skiapipeline::LayerDrawable::DrawLayer(context, canvas, layer, &source, &target, false);
		}) == CopyResult::Success;
	});
}

int RenderProxy::copySurfaceInto(ANativeWindow *window, int left, int top, int right, int bottom, SkBitmap *bitmap)
{
	// The TV needs some milliseconds for the picture, so the render thread does not wait for it.
	sk_sp<SkImage> video = atl::video_image(window, bitmap->width(), bitmap->height());
	return static_cast<int>(RenderThread::getInstance().queue().runSync([&]() {
		sk_sp<SkImage> image = video ? video : atl::window_image(window);
		if (!image)
			return CopyResult::SourceEmpty;
		SkRect source = SkRect::MakeLTRB(left, top, right, bottom);
		if (video)
			source = SkMatrix::Scale(static_cast<float>(video->width()) / ANativeWindow_getWidth(window),
			                         static_cast<float>(video->height()) / ANativeWindow_getHeight(window))
			             .mapRect(source);
		if (source.isEmpty())
			source = SkRect::MakeIWH(image->width(), image->height());
		else if (!source.intersect(SkRect::MakeIWH(image->width(), image->height())))
			return CopyResult::UnknownError;
		return render_into(bitmap, [&](GrDirectContext *, SkCanvas *canvas) {
			const SkRect target = SkRect::MakeIWH(bitmap->width(), bitmap->height());
			SkSamplingOptions sampling(source.width() == target.width() && source.height() == target.height() ? SkFilterMode::kNearest
			                                                                                                  : SkFilterMode::kLinear);
			SkPaint paint;
			paint.setBlendMode(SkBlendMode::kSrc);
			canvas->drawImageRect(image, source, target, sampling, &paint, SkCanvas::kFast_SrcRectConstraint);
			return true;
		});
	}));
}

void RenderProxy::prepareToDraw(Bitmap &bitmap)
{
	if (!RenderThread::hasInstance())
		return;
	sk_sp<Bitmap> target = sk_ref_sp(&bitmap);
	RenderThread &thread = RenderThread::getInstance();
	thread.queue().postAt(systemTime(SYSTEM_TIME_MONOTONIC), [target]() { CanvasContext::prepareToDraw(RenderThread::getInstance(), target.get()); });
}

int RenderProxy::copyHWBitmapInto(Bitmap *hwBitmap, SkBitmap *bitmap)
{
	return copyImageInto(hwBitmap->makeImage(), bitmap);
}

int RenderProxy::copyImageInto(const sk_sp<SkImage> &image, SkBitmap *bitmap)
{
	return static_cast<int>(RenderThread::getInstance().queue().runSync([&]() {
		return render_into(bitmap, [&](GrDirectContext *, SkCanvas *canvas) {
			canvas->drawImage(image, 0, 0);
			return true;
		});
	}));
}

bool RenderProxy::drawNodeInto(RenderNode *node, IContextFactory *contextFactory, SkBitmap *bitmap)
{
	RenderThread &thread = RenderThread::getInstance();
	return thread.queue().runSync([&]() {
		if (!thread.requireGrContext())
			return false;
		std::unique_ptr<CanvasContext> context(CanvasContext::create(thread, true, node, contextFactory));
		return render_into(bitmap, [&](GrDirectContext *, SkCanvas *canvas) {
			context->drawOnce(canvas);
			return true;
		}) == CopyResult::Success;
	});
}

void RenderProxy::preload()
{
	RenderThread::getInstance();
}

}
}
}
