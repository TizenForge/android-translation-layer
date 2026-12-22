#pragma once

// The backend hides its symbols. Apps link to these functions of libandroid.
#pragma GCC visibility push(default)
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <android/configuration.h>
#include <android/font.h>
#include <android/font_matcher.h>
#include <android/imagedecoder.h>
#include <android/input.h>
#include <android/looper.h>
#include <android/native_activity.h>
#include <android/sharedmem.h>
#include <android/sharedmem_jni.h>
#include <android/system_fonts.h>
#pragma GCC visibility pop
