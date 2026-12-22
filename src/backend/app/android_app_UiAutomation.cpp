#include <jni/Bitmap.h>
#include <renderthread/RenderProxy.h>

#include "backend_state.h"
#include "surface/surface.h"

EXPORT jboolean Java_android_app_UiAutomation_nativeScreenshot(JNIEnv *, jclass, jlong bitmap)
{
	sk_sp<SkImage> image = surface::screenshot();
	if (!image)
		return false;
	SkBitmap pixels;
	android::bitmap::toBitmap(bitmap).getSkBitmap(&pixels);
	return android::uirenderer::renderthread::RenderProxy::copyImageInto(image, &pixels) == 0;
}
