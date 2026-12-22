#include <android/permission_manager.h>

#include "backend.h"

EXPORT int32_t APermissionManager_checkPermission(const char *permission, pid_t pid, uid_t uid, int32_t *result)
{
	if (!permission || !result)
		return PERMISSION_MANAGER_STATUS_ERROR_UNKNOWN;
	JNIEnv *env = jni();
	bool attached = !env && java_vm()->AttachCurrentThread(&env, nullptr) == JNI_OK;
	if (!env)
		return PERMISSION_MANAGER_STATUS_SERVICE_UNAVAILABLE;
	int32_t status = PERMISSION_MANAGER_STATUS_SERVICE_UNAVAILABLE;
	env->PushLocalFrame(4);
	jclass thread = find_class(env, "android/app/ActivityThread");
	jobject app = env->CallStaticObjectMethod(thread, env->GetStaticMethodID(thread, "currentApplication", "()Landroid/app/Application;"));
	if (app) {
		jmethodID check_permission = env->GetMethodID(find_class(env, "android/content/Context"), "checkPermission", "(Ljava/lang/String;II)I");
		jint granted = env->CallIntMethod(app, check_permission, env->NewStringUTF(permission), jint(pid), jint(uid));
		status = env->ExceptionCheck() ? PERMISSION_MANAGER_STATUS_ERROR_UNKNOWN : PERMISSION_MANAGER_STATUS_OK;
		if (status == PERMISSION_MANAGER_STATUS_OK)
			*result = granted;
	}
	check(env, "APermissionManager_checkPermission");
	env->PopLocalFrame(nullptr);
	if (attached)
		java_vm()->DetachCurrentThread();
	return status;
}
