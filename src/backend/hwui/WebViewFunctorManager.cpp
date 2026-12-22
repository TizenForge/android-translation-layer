#include "WebViewFunctorManager.h"

// The web view is a platform window here, so no functor exists.
namespace android::uirenderer {

RenderMode WebViewFunctor_queryPlatformRenderMode()
{
	return RenderMode::OpenGL_ES;
}

int WebViewFunctor_create(void *data, const WebViewFunctorCallbacks &prototype, RenderMode functorMode)
{
	return -1;
}

void WebViewFunctor_release(int functor) {}

WebViewFunctor::~WebViewFunctor() {}
void WebViewFunctor::sync(const WebViewSyncData &syncData) const {}
void WebViewFunctor::drawGl(const DrawGlInfo &drawInfo) {}
void WebViewFunctor::initVk(const VkFunctorInitParams &params) {}
void WebViewFunctor::drawVk(const VkFunctorDrawParams &params) {}
void WebViewFunctor::postDrawVk() {}
void WebViewFunctor::removeOverlays() {}
void WebViewFunctor::onRemovedFromTree() {}

WebViewFunctorManager &WebViewFunctorManager::instance()
{
	static WebViewFunctorManager instance;
	return instance;
}

void WebViewFunctorManager::onContextDestroyed() {}
void WebViewFunctorManager::destroyFunctor(int functor) {}

sp<WebViewFunctor::Handle> WebViewFunctorManager::handleFor(int functor)
{
	return nullptr;
}

}
