#include "backend.h"

EXPORT jstring Java_android_os_Environment_native_1get_1app_1data_1dir(JNIEnv *env, jclass) { return env->NewStringUTF(app_data_dir()); }
