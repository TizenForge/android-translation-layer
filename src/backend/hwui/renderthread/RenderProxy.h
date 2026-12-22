/* Copyright (C) 2013 The Android Open Source Project */

#pragma once

#include <SkRefCnt.h>

#include <functional>
#include <vector>

#include "../FrameMetricsObserver.h"
#include "../IContextFactory.h"
#include "ColorMode.h"
#include "FrameInfo.h"
#include "Rect.h"
#include "SwapBehavior.h"
#include "hwui/Bitmap.h"

struct ANativeWindow;
#include <private/hwui/WebViewFunctor.h>
class SkImage;
class SkPicture;

namespace android {
namespace uirenderer {

class DeferredLayerUpdater;
class RenderNode;

namespace renderthread {

class CanvasContext;
class RenderThread;

namespace SyncResult {
enum {
	OK = 0,
	UIRedrawRequired = 1 << 0,
	LostSurfaceRewardIfFound = 1 << 1,
	ContextIsStopped = 1 << 2,
	FrameDropped = 1 << 3,
};
}

// The interface of the Java HardwareRenderer to its CanvasContext. All work runs on the render thread.
class RenderProxy {
public:
	RenderProxy(bool translucent, RenderNode *rootNode, IContextFactory *contextFactory);
	virtual ~RenderProxy();

	void setSwapBehavior(SwapBehavior) {}
	bool loadSystemProperties();
	void setName(const char *) {}

	void setSurface(ANativeWindow *window, bool enableTimeout = true);
	void setSurfaceControl(ASurfaceControl *) {}
	void allocateBuffers() {}
	bool pause();
	void setStopped(bool stopped);
	void setLightAlpha(uint8_t ambientShadowAlpha, uint8_t spotShadowAlpha);
	void setLightGeometry(const Vector3 &lightCenter, float lightRadius);
	void setOpaque(bool opaque);
	void setColorMode(ColorMode) {}
	int64_t *frameInfo() { return mFrameInfo; }
	int syncAndDrawFrame();
	void destroy();

	static void destroyFunctor(int functor);

	DeferredLayerUpdater *createTextureLayer();
	void buildLayer(RenderNode *node);
	bool copyLayerInto(DeferredLayerUpdater *layer, SkBitmap &bitmap);
	void pushLayerUpdate(DeferredLayerUpdater *layer);
	void cancelLayerUpdate(DeferredLayerUpdater *layer);
	void detachSurfaceTexture(DeferredLayerUpdater *layer);

	void destroyHardwareResources();
	static void trimMemory(int level);
	static void purgeCaches();
	static void overrideProperty(const char *name, const char *value);

	void fence();
	static int maxTextureSize();
	void stopDrawing();
	void notifyFramePending() {}

	void dumpProfileInfo(int, int) {}
	static void getMemoryUsage(size_t *cpuUsage, size_t *gpuUsage);
	static void rotateProcessStatsBuffer() {}
	static void setProcessStatsBuffer(int) {}
	int getRenderThreadTid();

	void addRenderNode(RenderNode *node, bool placeFront);
	void removeRenderNode(RenderNode *node);
	void drawRenderNode(RenderNode *node);
	void setContentDrawBounds(int left, int top, int right, int bottom) { mContentDrawBounds.set(left, top, right, bottom); }
	void setPictureCapturedCallback(const std::function<void(sk_sp<SkPicture> &&)> &callback);
	void setASurfaceTransactionCallback(const std::function<bool(int64_t, int64_t, int64_t)> &) {}
	void setPrepareSurfaceControlForWebviewCallback(const std::function<void()> &) {}
	void setFrameCallback(std::function<void(int64_t)> &&callback) { mFrameCallback = std::move(callback); }
	void setFrameCompleteCallback(std::function<void(int64_t)> &&callback) { mFrameCompleteCallback = std::move(callback); }

	void addFrameMetricsObserver(FrameMetricsObserver *observer);
	void removeFrameMetricsObserver(FrameMetricsObserver *observer);
	void setForceDark(bool enable);

	static int copySurfaceInto(ANativeWindow *window, int left, int top, int right, int bottom, SkBitmap *bitmap);
	static void prepareToDraw(Bitmap &bitmap);
	static int copyHWBitmapInto(Bitmap *hwBitmap, SkBitmap *bitmap);
	static int copyImageInto(const sk_sp<SkImage> &image, SkBitmap *bitmap);
	// Draws one frame of the node without a window.
	static bool drawNodeInto(RenderNode *node, IContextFactory *contextFactory, SkBitmap *bitmap);

	static void disableVsync() {}
	static void preload();

private:
	int syncAndDraw();

	RenderThread &mRenderThread;
	CanvasContext *mContext;
	RenderNode *mTargetNode;
	Rect mContentDrawBounds;
	std::vector<sp<DeferredLayerUpdater>> mLayers;
	int64_t mFrameInfo[UI_THREAD_FRAME_INFO_SIZE];
	std::function<void(int64_t)> mFrameCallback;
	std::function<void(int64_t)> mFrameCompleteCallback;
};

}
}
}
