/* Copyright (C) 2014 The Android Open Source Project */

#pragma once

#include "ColorMode.h"
#include "DamageAccumulator.h"
#include "FrameInfo.h"
#include "FrameMetricsReporter.h"
#include "IContextFactory.h"
#include "LayerUpdateQueue.h"
#include "Lighting.h"
#include "RenderNode.h"
#include "RenderThread.h"
#include "SwapBehavior.h"
#include "renderthread/RenderTask.h"

#include <SkBitmap.h>
#include <SkPicture.h>
#include <SkRect.h>
#include <SkSize.h>
#include <SkSurface.h>
#include <utils/Functor.h>

#include <functional>
#include <memory>
#include <set>
#include <string>
#include <vector>

struct ANativeWindow;
#include <private/hwui/WebViewFunctor.h>

namespace android {
namespace uirenderer {

class AnimationContext;
class DeferredLayerUpdater;
class ErrorHandler;
class Rect;

namespace renderthread {

// The renderer of one window. It does not own a buffer queue: draw() keeps the synchronised tree,
// and the compositor of the backend draws the tree into the one surface of the program.
class CanvasContext : public IFrameCallback {
public:
	static CanvasContext *create(RenderThread &thread, bool translucent, RenderNode *rootRenderNode, IContextFactory *contextFactory);
	virtual ~CanvasContext();

	bool createOrUpdateLayer(RenderNode *node, const DamageAccumulator &damageAccumulator, ErrorHandler *errorHandler);
	bool pinImages(std::vector<SkImage *> &mutableImages);
	bool pinImages(LsaVector<sk_sp<Bitmap>> &images) { return false; }
	void unpinImages();

	static void invokeFunctor(const RenderThread &thread, Functor *functor);
	static void prepareToDraw(const RenderThread &thread, Bitmap *bitmap);

	GrDirectContext *getGrContext() const { return mRenderThread.getGrContext(); }
	ASurfaceControl *getSurfaceControl() const { return nullptr; }
	int32_t getSurfaceControlGenerationId() const { return 0; }

	void setSurface(ANativeWindow *window);
	bool pauseSurface();
	void setStopped(bool stopped);
	bool hasSurface() const { return mWindow; }

	void setLightAlpha(uint8_t ambientShadowAlpha, uint8_t spotShadowAlpha);
	void setLightGeometry(const Vector3 &lightCenter, float lightRadius);
	void setOpaque(bool opaque) { mOpaque = opaque; }
	bool isSurfaceReady() const { return mWindow && !mStopped; }
	void prepareTree(TreeInfo &info, int64_t *uiFrameInfo, int64_t syncQueued, RenderNode *target);
	void draw();
	void destroy();

	void doFrame() override;
	void prepareAndDraw(RenderNode *node);
	void drawOnce(SkCanvas *canvas);

	void buildLayer(RenderNode *node);
	void markLayerInUse(RenderNode *node);

	void destroyHardwareResources();
	static void trimMemory(RenderThread &thread, int level);

	DeferredLayerUpdater *createTextureLayer();
	void stopDrawing();

	void addRenderNode(RenderNode *node, bool placeFront);
	void removeRenderNode(RenderNode *node);
	void setContentDrawBounds(const Rect &bounds) { mContentDrawBounds = bounds; }

	void addFrameMetricsObserver(FrameMetricsObserver *observer) { mFrameMetricsReporter.addObserver(observer); }
	void removeFrameMetricsObserver(FrameMetricsObserver *observer) { mFrameMetricsReporter.removeObserver(observer); }

	void enqueueFrameWork(std::function<void()> &&func) { func(); }
	int64_t getFrameNumber() const { return mFrameNumber; }
	void addFrameCompleteListener(std::function<void(int64_t)> &&func) { mFrameCompleteCallbacks.push_back(std::move(func)); }
	void setPictureCapturedCallback(const std::function<void(sk_sp<SkPicture> &&)> &callback) { mPictureCapturedCallback = callback; }

	void setForceDark(bool enable) { mUseForceDark = enable; }
	bool useForceDark() const { return mUseForceDark; }
	SkISize getNextFrameSize() const;

	bool mergeTransaction(ASurfaceTransaction *, ASurfaceControl *) { return false; }
	void prepareSurfaceControlForWebview() {}
	static CanvasContext *getActiveContext() { return nullptr; }

	static void renderFrame(SkCanvas *canvas, const std::vector<sp<RenderNode>> &nodes, bool opaque, const Rect &contentDrawBounds);

private:
	CanvasContext(RenderThread &thread, bool translucent, RenderNode *rootRenderNode, IContextFactory *contextFactory);

	void freePrefetchedLayers();
	void renderLayers();
	void compose(SkCanvas *canvas, bool keep_content);
	void capturePicture();

	RenderThread &mRenderThread;
	ANativeWindow *mWindow = nullptr;
	bool mStopped = false;
	// Incremented each time the CanvasContext is stopped. Used to ignore delayed messages that are triggered after stopping.
	int mGenerationID = 0;
	bool mHaveNewSurface = false;
	int32_t mLastFrameWidth = 0;
	int32_t mLastFrameHeight = 0;
	int64_t mFrameNumber = 1;
	int64_t mDamageId = 0;
	bool mOpaque;
	bool mUseForceDark = false;
	LightInfo mLightInfo;
	LightGeometry mLightGeometry = {{0, 0, 0}, 0};
	DamageAccumulator mDamageAccumulator;
	LayerUpdateQueue mLayerUpdateQueue;
	std::unique_ptr<AnimationContext> mAnimationContext;
	std::vector<sp<RenderNode>> mRenderNodes;
	std::vector<sk_sp<SkImage>> mPinnedImages;
	FrameInfo mFrameInfo;
	FrameMetricsReporter mFrameMetricsReporter;
	std::set<RenderNode *> mPrefetchedLayers;
	std::shared_ptr<bool> mAlive = std::make_shared<bool>();
	Rect mContentDrawBounds;
	std::vector<std::function<void(int64_t)>> mFrameCompleteCallbacks;
	std::function<void(sk_sp<SkPicture> &&)> mPictureCapturedCallback;
};

}
}
}
