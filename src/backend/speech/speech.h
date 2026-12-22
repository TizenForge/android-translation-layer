#pragma once

#include "backend.h"

jstring take_text(JNIEnv *env, char *text);
std::string utf(JNIEnv *env, jstring value);
// Events of the engine can still be in the queue of the main thread, and they need the weak reference.
void release_on_main(void *java);
