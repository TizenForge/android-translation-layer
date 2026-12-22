#pragma once

#include <jni.h>
#include <utils/StrongPointer.h>

struct ANativeWindow;

namespace android {

sp<ANativeWindow> SurfaceTexture_getNativeWindow(JNIEnv *env, jobject surface_texture);

}
