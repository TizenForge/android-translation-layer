#include "backend.h"

EXPORT jboolean Java_android_app_role_RoleManager_native_1is_1home(JNIEnv *, jclass)
{
	return atltv_is_home();
}
