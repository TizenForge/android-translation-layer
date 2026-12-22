/* Copyright (C) 2013 The Android Open Source Project */

#include "DeferredLayerUpdater.h"

#include "renderthread/RenderThread.h"
#include "utils/PaintUtils.h"

namespace android {
namespace uirenderer {

DeferredLayerUpdater::DeferredLayerUpdater(RenderState &renderState) : mRenderState(renderState)
{
	renderState.registerContextCallback(this);
}

DeferredLayerUpdater::~DeferredLayerUpdater()
{
	mRenderState.removeContextCallback(this);
	destroyLayer();
}

void DeferredLayerUpdater::destroyLayer()
{
	if (!mLayer)
		return;
	mLayer->postDecStrong();
	mLayer = nullptr;
	mUpdateTexImage = true;
}

void DeferredLayerUpdater::setPaint(const SkPaint *paint)
{
	mAlpha = PaintUtils::getAlphaDirect(paint);
	mMode = PaintUtils::getBlendModeDirect(paint);
	mColorFilter = paint ? paint->refColorFilter() : nullptr;
}

void DeferredLayerUpdater::apply()
{
	if (!mLayer)
		mLayer = new Layer(mRenderState, mColorFilter, mAlpha, mMode);
	mLayer->setColorFilter(mColorFilter);
	mLayer->setAlpha(mAlpha, mMode);
	if (!mSource)
		return;

	if (mUpdateTexImage) {
		mUpdateTexImage = false;
		SkMatrix transform;
		if (sk_sp<SkImage> image = mSource->image(&transform)) {
			mLayer->setBlend(mBlend);
			mLayer->setForceFilter(mWidth != image->width() || mHeight != image->height());
			mLayer->setSize(mWidth, mHeight);
			mLayer->getTexTransform() = transform;
			mLayer->setImage(image);
		}
	}
	if (mTransform)
		mLayer->getTransform() = *mTransform;
	mTransform.reset();
}

void DeferredLayerUpdater::detachSurfaceTexture()
{
	if (!mSource)
		return;
	destroyLayer();
	mSource.reset();
}

}
}
