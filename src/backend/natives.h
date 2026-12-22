#pragma once

#include <jni.h>

#include <SkCanvas.h>

#pragma GCC visibility push(hidden)

// Registers the native methods of the files that come from Android.
void register_natives(JNIEnv *env);
// A Java canvas that draws to the Skia canvas. It must not outlive the Skia canvas.
jobject new_java_canvas(JNIEnv *env, SkCanvas *canvas);

#pragma GCC visibility pop
