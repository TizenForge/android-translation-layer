/* Copyright (C) 2014 The Android Open Source Project */

#include "CanvasContext.h"

#include <android/native_window.h>
#include <gui/TraceUtils.h>

#include <sstream>

#include <SkImagePriv.h>
#include <SkPictureRecorder.h>

#include "AnimationContext.h"
#include "DeferredLayerUpdater.h"
#include "DeviceInfo.h"
#include "Properties.h"
#include "hwui/Bitmap.h"
#include "host.h"
#include "pipeline/skia/RenderNodeDrawable.h"
#include "pipeline/skia/SkiaDisplayList.h"
#include "pipeline/skia/SkiaLayer.h"
#include "LightingInfo.h"
#include "utils/TimeUtils.h"

#define LAYER_SIZE 256
#define TRIM_MEMORY_COMPLETE 80
#define TRIM_MEMORY_UI_HIDDEN 20

namespace android {
namespace uirenderer {
namespace renderthread {

using skiapipeline::RenderNodeDrawable;
using skiapipeline::SkiaDisplayList;

CanvasContext *CanvasContext::create(RenderThread &thread, bool translucent, RenderNode *rootRenderNode, IContextFactory *contextFactory)
{
	return new CanvasContext(thread, translucent, rootRenderNode, contextFactory);
}

CanvasContext::CanvasContext(RenderThread &thread, bool translucent, RenderNode *rootRenderNode, IContextFactory *contextFactory)
    : mRenderThread(thread),
      mOpaque(!translucent),
      mAnimationContext(contextFactory->createAnimationContext(thread.timeLord())),
      mContentDrawBounds(0, 0, 0, 0)
{
	rootRenderNode->makeRoot();
	mRenderNodes.emplace_back(rootRenderNode);
}

CanvasContext::~CanvasContext()
{
	destroy();
	for (auto &node : mRenderNodes)
		node->clearRoot();
	mRenderNodes.clear();
}

void CanvasContext::invokeFunctor(const RenderThread &, Functor *functor)
{
	(*functor)(DrawGlInfo::kModeProcessNoContext, nullptr);
}

void CanvasContext::prepareToDraw(const RenderThread &thread, Bitmap *bitmap)
{
	GrDirectContext *context = thread.getGrContext();
	if (!context || bitmap->isHardware())
		return;
	auto image = bitmap->makeImage();
	if (!image)
		return;
	// Skia increments the pin count only on success. Unpin always decrements it.
	if (!SkImage_pinAsTexture(image.get(), context))
		return;
	SkImage_unpinAsTexture(image.get(), context);
	// A frame can be far away: without a submit the uploads stay in the queue.
	context->flushAndSubmit();
}

void CanvasContext::addRenderNode(RenderNode *node, bool placeFront)
{
	int pos = placeFront ? 0 : static_cast<int>(mRenderNodes.size());
	node->makeRoot();
	mRenderNodes.emplace(mRenderNodes.begin() + pos, node);
}

void CanvasContext::removeRenderNode(RenderNode *node)
{
	node->clearRoot();
	mRenderNodes.erase(std::remove(mRenderNodes.begin(), mRenderNodes.end(), node), mRenderNodes.end());
}

void CanvasContext::destroy()
{
	stopDrawing();
	setSurface(nullptr);
	freePrefetchedLayers();
	destroyHardwareResources();
	mAnimationContext->destroy();
}

void CanvasContext::setSurface(ANativeWindow *window)
{
	if (window)
		ANativeWindow_acquire(window);
	if (mWindow) {
		if (mWindow != window)
			atl::set_window_content(mWindow, nullptr);
		ANativeWindow_release(mWindow);
	}
	mWindow = window;
	if (window) {
		mHaveNewSurface = true;
	} else {
		mRenderThread.removeFrameCallback(this);
		mGenerationID++;
	}
}

bool CanvasContext::pauseSurface()
{
	mGenerationID++;
	return mRenderThread.removeFrameCallback(this);
}

void CanvasContext::setStopped(bool stopped)
{
	if (mStopped == stopped)
		return;
	mStopped = stopped;
	if (stopped) {
		mGenerationID++;
		mRenderThread.removeFrameCallback(this);
	} else {
		mHaveNewSurface = true;
	}
}

void CanvasContext::setLightAlpha(uint8_t ambientShadowAlpha, uint8_t spotShadowAlpha)
{
	mLightInfo.ambientShadowAlpha = ambientShadowAlpha;
	mLightInfo.spotShadowAlpha = spotShadowAlpha;
}

void CanvasContext::setLightGeometry(const Vector3 &lightCenter, float lightRadius)
{
	mLightGeometry.center = lightCenter;
	mLightGeometry.radius = lightRadius;
}

bool CanvasContext::pinImages(std::vector<SkImage *> &mutableImages)
{
	if (!getGrContext())
		return false;
	for (SkImage *image : mutableImages) {
		if (!SkImage_pinAsTexture(image, getGrContext()))
			return false;
		mPinnedImages.emplace_back(sk_ref_sp(image));
	}
	return true;
}

void CanvasContext::unpinImages()
{
	for (auto &image : mPinnedImages)
		SkImage_unpinAsTexture(image.get(), getGrContext());
	mPinnedImages.clear();
}

bool CanvasContext::createOrUpdateLayer(RenderNode *node, const DamageAccumulator &damageAccumulator, ErrorHandler *errorHandler)
{
    // compute the size of the surface (i.e. texture) to be allocated for this layer
    const int surfaceWidth = ceilf(node->getWidth() / float(LAYER_SIZE)) * LAYER_SIZE;
    const int surfaceHeight = ceilf(node->getHeight() / float(LAYER_SIZE)) * LAYER_SIZE;

    SkSurface* layer = node->getLayerSurface();
    if (!layer || layer->width() != surfaceWidth || layer->height() != surfaceHeight) {
        SkImageInfo info;
        info = SkImageInfo::Make(surfaceWidth, surfaceHeight, kN32_SkColorType,
                                 kPremul_SkAlphaType, SkColorSpace::MakeSRGB());
        SkSurfaceProps props(0, kUnknown_SkPixelGeometry);
        SkASSERT(mRenderThread.getGrContext() != nullptr);
        node->setLayerSurface(SkSurface::MakeRenderTarget(mRenderThread.getGrContext(),
                                                          SkBudgeted::kYes, info, 0,
                                                          kBottomLeft_GrSurfaceOrigin, &props));
        if (node->getLayerSurface()) {
            // update the transform in window of the layer to reset its origin wrt light source
            // position
            Matrix4 windowTransform;
            damageAccumulator.computeCurrentTransform(&windowTransform);
            node->getSkiaLayer()->inverseTransformInWindow.loadInverse(windowTransform);
        } else {
            String8 cachesOutput;
            mRenderThread.cacheManager().dumpMemoryUsage(cachesOutput,
                                                         &mRenderThread.renderState());
            ALOGE("%s", cachesOutput.c_str());
            if (errorHandler) {
                std::ostringstream err;
                err << "Unable to create layer for " << node->getName();
                const int maxTextureSize = DeviceInfo::get()->maxTextureSize();
                err << ", size " << info.width() << "x" << info.height() << " max size "
                    << maxTextureSize << " color type " << (int)info.colorType() << " has context "
                    << (int)(mRenderThread.getGrContext() != nullptr);
                errorHandler->onError(err.str());
            }
        }
        return true;
    }
    return false;
}

void CanvasContext::renderLayers()
{
	LightingInfo::updateLighting(mLightGeometry, mLightInfo);
	[this]() {
    sk_sp<GrDirectContext> cachedContext;

    // Render all layers that need to be updated, in order.
    for (size_t i = 0; i < mLayerUpdateQueue.entries().size(); i++) {
        RenderNode* layerNode = mLayerUpdateQueue.entries()[i].renderNode.get();
        // only schedule repaint if node still on layer - possible it may have been
        // removed during a dropped frame, but layers may still remain scheduled so
        // as not to lose info on what portion is damaged
        if (CC_UNLIKELY(layerNode->getLayerSurface() == nullptr)) {
            continue;
        }
        SkASSERT(layerNode->getLayerSurface());
        SkiaDisplayList* displayList = layerNode->getDisplayList().asSkiaDl();
        if (!displayList || displayList->isEmpty()) {
            ALOGE("%p drawLayers(%s) : missing drawable", layerNode, layerNode->getName());
            return;
        }

        const Rect& layerDamage = mLayerUpdateQueue.entries()[i].damage;

        SkCanvas* layerCanvas = layerNode->getLayerSurface()->getCanvas();

        int saveCount = layerCanvas->save();
        SkASSERT(saveCount == 1);

        layerCanvas->androidFramework_setDeviceClipRestriction(layerDamage.toSkIRect());

        // TODO: put localized light center calculation and storage to a drawable related code.
        // It does not seem right to store something localized in a global state
        // fix here and in recordLayers
        const Vector3 savedLightCenter(LightingInfo::getLightCenterRaw());
        Vector3 transformedLightCenter(savedLightCenter);
        // map current light center into RenderNode's coordinate space
        layerNode->getSkiaLayer()->inverseTransformInWindow.mapPoint3d(transformedLightCenter);
        LightingInfo::setLightCenterRaw(transformedLightCenter);

        const RenderProperties& properties = layerNode->properties();
        const SkRect bounds = SkRect::MakeWH(properties.getWidth(), properties.getHeight());
        if (properties.getClipToBounds() && layerCanvas->quickReject(bounds)) {
            return;
        }

        ATRACE_FORMAT("drawLayer [%s] %.1f x %.1f", layerNode->getName(), bounds.width(),
                      bounds.height());

        layerNode->getSkiaLayer()->hasRenderedSinceRepaint = false;
        layerCanvas->clear(SK_ColorTRANSPARENT);

        RenderNodeDrawable root(layerNode, layerCanvas, false);
        root.forceDraw(layerCanvas);
        layerCanvas->restoreToCount(saveCount);

        LightingInfo::setLightCenterRaw(savedLightCenter);

        // cache the current context so that we can defer flushing it until
        // either all the layers have been rendered or the context changes
        GrDirectContext* currentContext =
            GrAsDirectContext(layerNode->getLayerSurface()->getCanvas()->recordingContext());
        if (cachedContext.get() != currentContext) {
            if (cachedContext.get()) {
                ATRACE_NAME("flush layers (context changed)");
                cachedContext->flushAndSubmit();
            }
            cachedContext.reset(SkSafeRef(currentContext));
        }
    }

    if (cachedContext.get()) {
        ATRACE_NAME("flush layers");
        cachedContext->flushAndSubmit();
    }
}();
	mLayerUpdateQueue.clear();
}

void CanvasContext::renderFrame(SkCanvas *canvas, const std::vector<sp<RenderNode>> &nodes, bool opaque, const Rect &contentDrawBounds)
{
	auto nodeBounds = [](RenderNode &node) {
		auto &props = node.properties();
		return Rect(props.getLeft(), props.getTop(), props.getRight(), props.getBottom());
	};
	SkAutoCanvasRestore saver(canvas, true);
	if (!opaque)
		canvas->clear(SK_ColorTRANSPARENT);
    if (1 == nodes.size()) {
        if (!nodes[0]->nothingToDraw()) {
            RenderNodeDrawable root(nodes[0].get(), canvas);
            root.draw(canvas);
        }
    } else if (0 == nodes.size()) {
        // nothing to draw
    } else {
        // It there are multiple render nodes, they are laid out as follows:
        // #0 - backdrop (content + caption)
        // #1 - content (local bounds are at (0,0), will be translated and clipped to backdrop)
        // #2 - additional overlay nodes
        // Usually the backdrop cannot be seen since it will be entirely covered by the content.
        // While
        // resizing however it might become partially visible. The following render loop will crop
        // the
        // backdrop against the content and draw the remaining part of it. It will then draw the
        // content
        // cropped to the backdrop (since that indicates a shrinking of the window).
        //
        // Additional nodes will be drawn on top with no particular clipping semantics.

        // Usually the contents bounds should be mContentDrawBounds - however - we will
        // move it towards the fixed edge to give it a more stable appearance (for the moment).
        // If there is no content bounds we ignore the layering as stated above and start with 2.

        // Backdrop bounds in render target space
        const Rect backdrop = nodeBounds(*nodes[0]);

        // Bounds that content will fill in render target space (note content node bounds may be
        // bigger)
        Rect content(contentDrawBounds.getWidth(), contentDrawBounds.getHeight());
        content.translate(backdrop.left, backdrop.top);
        if (!content.contains(backdrop) && !nodes[0]->nothingToDraw()) {
            // Content doesn't entirely overlap backdrop, so fill around content (right/bottom)

            // Note: in the future, if content doesn't snap to backdrop's left/top, this may need to
            // also fill left/top. Currently, both 2up and freeform position content at the top/left
            // of
            // the backdrop, so this isn't necessary.
            RenderNodeDrawable backdropNode(nodes[0].get(), canvas);
            if (content.right < backdrop.right) {
                // draw backdrop to right side of content
                SkAutoCanvasRestore acr(canvas, true);
                canvas->clipRect(SkRect::MakeLTRB(content.right, backdrop.top, backdrop.right,
                                                  backdrop.bottom));
                backdropNode.draw(canvas);
            }
            if (content.bottom < backdrop.bottom) {
                // draw backdrop to bottom of content
                // Note: bottom fill uses content left/right, to avoid overdrawing left/right fill
                SkAutoCanvasRestore acr(canvas, true);
                canvas->clipRect(SkRect::MakeLTRB(content.left, content.bottom, content.right,
                                                  backdrop.bottom));
                backdropNode.draw(canvas);
            }
        }

        RenderNodeDrawable contentNode(nodes[1].get(), canvas);
        if (!backdrop.isEmpty()) {
            // content node translation to catch up with backdrop
            float dx = backdrop.left - contentDrawBounds.left;
            float dy = backdrop.top - contentDrawBounds.top;

            SkAutoCanvasRestore acr(canvas, true);
            canvas->translate(dx, dy);
            const SkRect contentLocalClip =
                    SkRect::MakeXYWH(contentDrawBounds.left, contentDrawBounds.top,
                                     backdrop.getWidth(), backdrop.getHeight());
            canvas->clipRect(contentLocalClip);
            contentNode.draw(canvas);
        } else {
            SkAutoCanvasRestore acr(canvas, true);
            contentNode.draw(canvas);
        }

        // remaining overlay nodes, simply defer
        for (size_t index = 2; index < nodes.size(); index++) {
            if (!nodes[index]->nothingToDraw()) {
                SkAutoCanvasRestore acr(canvas, true);
                RenderNodeDrawable overlayNode(nodes[index].get(), canvas);
                overlayNode.draw(canvas);
            }
        }
    }
}

void CanvasContext::prepareTree(TreeInfo &info, int64_t *uiFrameInfo, int64_t syncQueued, RenderNode *target)
{
	mRenderThread.removeFrameCallback(this);

	mFrameInfo.importUiThreadInfo(uiFrameInfo);
	mFrameInfo.set(FrameInfoIndex::SyncQueued) = syncQueued;
	mFrameInfo.markSyncStart();

	info.damageAccumulator = &mDamageAccumulator;
	info.layerUpdateQueue = &mLayerUpdateQueue;
	info.damageGenerationId = mDamageId++;
	info.out.canDrawThisFrame = true;

	mAnimationContext->startFrame(info.mode);
	for (const sp<RenderNode> &node : mRenderNodes) {
		// Only the primary target node will be drawn full - all other nodes would get drawn in real time mode.
		info.mode = node.get() == target ? TreeInfo::MODE_FULL : TreeInfo::MODE_RT_ONLY;
		node->prepareTree(info);
	}
	mAnimationContext->runRemainingAnimations(info);
	freePrefetchedLayers();

	if (!hasSurface()) {
		mFrameInfo.addFlag(FrameInfoFlags::SkippedFrame);
		info.out.canDrawThisFrame = false;
		return;
	}
	if (mRenderNodes.size() > 2 && !mRenderNodes[1]->isRenderable()) {
		info.out.canDrawThisFrame = false;
		mFrameInfo.addFlag(FrameInfoFlags::SkippedFrame);
	}

	if (info.out.hasAnimations || !info.out.canDrawThisFrame) {
		if (!Properties::enableRTAnimations)
			info.out.requiresUiRedraw = true;
		if (!info.out.requiresUiRedraw) {
			mRenderThread.postFrameCallback(this);
			return;
		}
	}
	if (info.out.animatedImageDelay == TreeInfo::Out::kNoAnimatedImageDelay)
		return;
	// Subtract the time of one frame so it can be displayed on time.
	const nsecs_t delay = info.out.animatedImageDelay - mRenderThread.timeLord().frameIntervalNanos();
	if (delay <= 0) {
		mRenderThread.postFrameCallback(this);
		return;
	}
	RenderThread *thread = &mRenderThread;
	std::weak_ptr<bool> alive = mAlive;
	thread->queue().postDelayed(delay, [this, alive, id = mGenerationID]() {
		if (!alive.expired() && mGenerationID == id)
			mRenderThread.postFrameCallback(this);
	});
}

void CanvasContext::stopDrawing()
{
	mRenderThread.removeFrameCallback(this);
	mAnimationContext->pauseAnimators();
	mGenerationID++;
}

void CanvasContext::draw()
{
	SkRect dirty;
	mDamageAccumulator.finish(&dirty);

	const int32_t width = ANativeWindow_getWidth(mWindow);
	const int32_t height = ANativeWindow_getHeight(mWindow);
	const bool redraw = mHaveNewSurface || width != mLastFrameWidth || height != mLastFrameHeight;
	if (dirty.isEmpty() && Properties::skipEmptyFrames && !redraw) {
		mFrameInfo.addFlag(FrameInfoFlags::SkippedFrame);
		if (GrDirectContext *context = getGrContext())
			context->flushAndSubmit();
		// Notify the callbacks, so the app does not wait for a frame that does not come.
		for (auto &callback : mFrameCompleteCallbacks)
			callback(-1);
		mFrameCompleteCallbacks.clear();
		return;
	}
	mHaveNewSurface = false;
	mLastFrameWidth = width;
	mLastFrameHeight = height;

	mFrameInfo.markIssueDrawCommandsStart();
	renderLayers();
	if (mPictureCapturedCallback)
		capturePicture();
	atl::set_window_content(mWindow, [this](SkCanvas *canvas) { compose(canvas, true); });
	atl::request_composite();
	mFrameInfo.markSwapBuffers();
	mFrameInfo.markSwapBuffersCompleted();
	mFrameInfo.markFrameCompleted();
	mFrameInfo.set(FrameInfoIndex::GpuCompleted) = mFrameInfo[FrameInfoIndex::FrameCompleted];

	const int64_t frame = mFrameNumber++;
	if (!mFrameCompleteCallbacks.empty()) {
		atl::after_composite([callbacks = std::move(mFrameCompleteCallbacks), frame]() {
			for (auto &callback : callbacks)
				callback(frame);
		});
		mFrameCompleteCallbacks.clear();
	}
	mFrameMetricsReporter.reportFrameMetrics(mFrameInfo.data(), false);
	mRenderThread.cacheManager().onFrameCompleted();
}

// The compositor gives a canvas with the windows below, so a translucent window must not clear it there.
void CanvasContext::compose(SkCanvas *canvas, bool keep_content)
{
	LightingInfo::updateLighting(mLightGeometry, mLightInfo);
	renderFrame(canvas, mRenderNodes, keep_content || mOpaque, mContentDrawBounds);
}

void CanvasContext::capturePicture()
{
	SkPictureRecorder recorder;
	SkCanvas *canvas = recorder.beginRecording(mLastFrameWidth, mLastFrameHeight);
	bool enabled = Properties::skpCaptureEnabled;
	Properties::skpCaptureEnabled = true;
	compose(canvas, false);
	Properties::skpCaptureEnabled = enabled;
	std::invoke(mPictureCapturedCallback, recorder.finishRecordingAsPicture());
}

void CanvasContext::doFrame()
{
	if (isSurfaceReady())
		prepareAndDraw(nullptr);
}

SkISize CanvasContext::getNextFrameSize() const
{
	if (!mWindow)
		return {INT32_MAX, INT32_MAX};
	return {ANativeWindow_getWidth(mWindow), ANativeWindow_getHeight(mWindow)};
}

void CanvasContext::prepareAndDraw(RenderNode *node)
{
	TimeLord &time = mRenderThread.timeLord();
	nsecs_t vsync = time.computeFrameTimeNanos();
	int64_t frameInfo[UI_THREAD_FRAME_INFO_SIZE];
	UiFrameInfoBuilder(frameInfo)
	    .addFlag(FrameInfoFlags::RTAnimation)
	    .setVsync(vsync, vsync, time.lastVsyncId(), time.lastFrameDeadline(), time.frameIntervalNanos());

	TreeInfo info(TreeInfo::MODE_RT_ONLY, *this);
	prepareTree(info, frameInfo, systemTime(SYSTEM_TIME_MONOTONIC), node);
	if (info.out.canDrawThisFrame)
		draw();
}

void CanvasContext::drawOnce(SkCanvas *canvas)
{
	int64_t frameInfo[UI_THREAD_FRAME_INFO_SIZE];
	nsecs_t now = systemTime(SYSTEM_TIME_MONOTONIC);
	UiFrameInfoBuilder(frameInfo)
	    .addFlag(FrameInfoFlags::SurfaceCanvas)
	    .setVsync(now, now, UiFrameInfoBuilder::INVALID_VSYNC_ID, UiFrameInfoBuilder::UNKNOWN_DEADLINE, UiFrameInfoBuilder::UNKNOWN_FRAME_INTERVAL);
	TreeInfo info(TreeInfo::MODE_FULL, *this);
	prepareTree(info, frameInfo, now, mRenderNodes[0].get());
	renderLayers();
	compose(canvas, false);
}

void CanvasContext::markLayerInUse(RenderNode *node)
{
	if (mPrefetchedLayers.erase(node))
		node->decStrong(nullptr);
}

void CanvasContext::freePrefetchedLayers()
{
	for (auto &node : mPrefetchedLayers) {
		ALOGW("Incorrectly called buildLayer on View: %s, destroying layer...", node->getName());
		node->destroyLayers();
		node->decStrong(nullptr);
	}
	mPrefetchedLayers.clear();
}

void CanvasContext::buildLayer(RenderNode *node)
{
	if (!mRenderThread.requireGrContext())
		return;

	// buildLayer() will leave the tree in an unknown state, so we must stop drawing
	stopDrawing();

	TreeInfo info(TreeInfo::MODE_FULL, *this);
	info.damageAccumulator = &mDamageAccumulator;
	info.layerUpdateQueue = &mLayerUpdateQueue;
	info.runAnimations = false;
	node->prepareTree(info);
	SkRect ignore;
	mDamageAccumulator.finish(&ignore);
	// Tickle the GENERIC property on node to mark it as dirty for damaging purposes when the frame is actually drawn
	node->setPropertyFieldsDirty(RenderNode::GENERIC);

	renderLayers();

	node->incStrong(nullptr);
	mPrefetchedLayers.insert(node);
}

void CanvasContext::destroyHardwareResources()
{
	stopDrawing();
	if (!getGrContext())
		return;
	freePrefetchedLayers();
	for (const sp<RenderNode> &node : mRenderNodes)
		node->destroyHardwareResources();
	unpinImages();
	mRenderThread.cacheManager().trimStaleResources();
	if (mWindow)
		atl::set_window_content(mWindow, nullptr);
}

void CanvasContext::trimMemory(RenderThread &thread, int level)
{
	// The video and the canvas of the app share the GL context, so it stays alive.
	if (level >= TRIM_MEMORY_COMPLETE)
		thread.cacheManager().trimMemory(CacheManager::TrimMemoryMode::Complete);
	else if (level >= TRIM_MEMORY_UI_HIDDEN)
		thread.cacheManager().trimMemory(CacheManager::TrimMemoryMode::UiHidden);
}

DeferredLayerUpdater *CanvasContext::createTextureLayer()
{
	mRenderThread.requireGrContext();
	return new DeferredLayerUpdater(mRenderThread.renderState());
}

}
}
}
