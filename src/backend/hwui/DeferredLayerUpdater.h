/* Copyright (C) 2013 The Android Open Source Project */

#pragma once

#include <SkBlendMode.h>
#include <SkColorFilter.h>
#include <SkImage.h>
#include <SkMatrix.h>

#include <memory>
#include <optional>

#include "Layer.h"
#include "Rect.h"
#include "host.h"
#include "renderstate/RenderState.h"

namespace android {
namespace uirenderer {

// Container to hold the properties a layer should be set to at the start of a render pass
class DeferredLayerUpdater : public VirtualLightRefBase, public IGpuContextCallback {
public:
	explicit DeferredLayerUpdater(RenderState &renderState);
	~DeferredLayerUpdater();

	bool setSize(int width, int height)
	{
		bool changed = mWidth != width || mHeight != height;
		mWidth = width;
		mHeight = height;
		return changed;
	}
	int getWidth() { return mWidth; }
	int getHeight() { return mHeight; }

	bool setBlend(bool blend)
	{
		bool changed = blend != mBlend;
		mBlend = blend;
		return changed;
	}

	void setTextureSource(std::shared_ptr<atl::TextureSource> source) { mSource = std::move(source); }
	void updateTexImage() { mUpdateTexImage = true; }
	void setTransform(const SkMatrix *matrix) { mTransform = matrix ? std::optional(*matrix) : std::nullopt; }
	void setPaint(const SkPaint *paint);
	void apply();
	Layer *backingLayer() { return mLayer; }
	void detachSurfaceTexture();
	void destroyLayer();

protected:
	void onContextDestroyed() override { destroyLayer(); }

private:
	RenderState &mRenderState;
	int mWidth = 0;
	int mHeight = 0;
	bool mBlend = false;
	sk_sp<SkColorFilter> mColorFilter;
	int mAlpha = 255;
	SkBlendMode mMode = SkBlendMode::kSrcOver;
	std::shared_ptr<atl::TextureSource> mSource;
	std::optional<SkMatrix> mTransform;
	bool mUpdateTexImage = true;
	Layer *mLayer = nullptr;
};

}
}
