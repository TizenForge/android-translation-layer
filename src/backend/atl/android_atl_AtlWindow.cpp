#include "backend.h"

EXPORT void Java_android_atl_AtlWindow_native_1lend(JNIEnv *, jclass, jboolean lend)
{
	native_gl_lend(lend);
}
